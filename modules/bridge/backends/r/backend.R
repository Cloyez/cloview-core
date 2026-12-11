# Reference R backend for the cloview bridge, protocol "cloview-bridge/1": renders plots
# to PNG/SVG files + coordmaps (:ui/image, :ui/interactive-plot) and interactive htmlwidgets
# to HTML bundles (:ui/webview) via cloview.bridge.plot and cloview.bridge.plot-r
# (docs/02.Reference/40.plots-webview-stream.md).
#
#   Rscript --vanilla backend.R [plots.R ...]      (default: plots.R next to this file)
#
# Packages: jsonlite (MIT, required). Used when installed: ggplot2 (MIT) for the
# example plots, ragg (MIT) for PNG, svglite (GPL-2|GPL-3) for SVG; otherwise the
# grDevices png()/svg() devices that ship with R.
#
# STATUS (2026-10-26): run on Linux with R 4.3.3 and Ubuntu 24.04's jsonlite 1.8.8,
# ggplot2 3.4.4, ragg 1.2.7 and svglite 2.1.3, both over a raw pipe and through the
# cloview launcher on Clojure/JVM and ClojureCLR (modules/bridge/test/.../plot_r_test.cljc);
# through the launcher also on Windows (GitHub's windows-2025 runner) with R 4.6.1 and
# CRAN's jsonlite 2.0.0, ggplot2 4.0.3, ragg 1.5.2 and svglite 2.2.2.
# Not yet run on macOS.
#
# The rules every bridge backend follows:
#   1. answer "$/initialize" with {protocol, name, version, methods};
#   2. answer each request exactly once (result or error);
#   3. never write anything but protocol messages to stdout. Console output produced
#      while a plot is drawn is captured and copied to stderr;
#   4. exit on "$/shutdown" (after replying) and when stdin reaches EOF (the GUI is gone).
# Requests are handled one at a time, in order. A "$/cancel" can therefore only ever
# name a request that has already been answered, and is ignored; the GUI side already
# reported it as cancelled and drops the late answer.

if (!requireNamespace("jsonlite", quietly = TRUE)) {
  message("cloview R backend: the jsonlite package is required (install.packages(\"jsonlite\"))")
  quit(save = "no", status = 3)
}

PROTOCOL <- "cloview-bridge/1"
VERSION <- "0.1.0"

if (!exists("%||%", envir = baseenv())) `%||%` <- function(a, b) if (is.null(a)) b else a   # base R >= 4.4 has it

has <- function(pkg) requireNamespace(pkg, quietly = TRUE)

script_dir <- function() {
  a <- grep("^--file=", commandArgs(trailingOnly = FALSE), value = TRUE)
  if (length(a)) dirname(normalizePath(sub("^--file=", "", a[1]))) else getwd()
}

# ---------------------------------------------------------------------------
# wire

# The protocol is UTF-8 whatever locale the GUI gave this process (a GUI app on macOS,
# or a minimal container, may start it with LANG unset, i.e. the C locale). Text in plots
# wants a UTF-8 LC_CTYPE too, so switch to one when the native encoding is not UTF-8.
for (loc in c("C.UTF-8", "en_US.UTF-8", "UTF-8")) {
  if (isTRUE(l10n_info()[["UTF-8"]])) break
  invisible(suppressWarnings(Sys.setlocale("LC_CTYPE", loc)))
}

# stdin() is R's console; file("stdin") is the process's standard input. It is opened
# WITHOUT re-encoding: a connection encoding would convert to the native encoding and stop
# at the first character it cannot represent. Lines are read as bytes and marked UTF-8.
input <- file("stdin", open = "r")
output <- stdout()

read_message_line <- function() readLines(input, n = 1, warn = FALSE, encoding = "UTF-8")

send <- function(msg) {
  line <- enc2utf8(as.character(jsonlite::toJSON(msg, auto_unbox = TRUE, null = "null", na = "null", digits = NA)))
  writeLines(line, con = output, useBytes = TRUE)   # the UTF-8 bytes as they are
  flush(output)
}

result_msg <- function(id, result) list(jsonrpc = "2.0", id = id, result = result)

error_msg <- function(id, code, message, data = NULL) {
  err <- list(code = code, message = message)
  if (!is.null(data)) err$data <- data
  list(jsonrpc = "2.0", id = id, error = err)
}

# ---------------------------------------------------------------------------
# plots and htmlwidgets

PLOTS <- list()
WIDGETS <- list()

load_plots <- function(files) {
  env <- new.env(parent = globalenv())
  # rule 3: whatever a plots file prints while it loads goes to stderr, not into the
  # first protocol message
  console <- utils::capture.output(for (f in files) sys.source(f, envir = env))
  if (length(console)) message(paste(console, collapse = "\n"))
  for (fn in ls(env, pattern = "^plot_")) PLOTS[[sub("^plot_", "", fn)]] <<- get(fn, envir = env)
  for (fn in ls(env, pattern = "^widget_")) WIDGETS[[sub("^widget_", "", fn)]] <<- get(fn, envir = env)
}

OUT_DIR <- Sys.getenv("CLOVIEW_R_OUT", file.path(tempdir(), "cloview-r"))
dir.create(OUT_DIR, recursive = TRUE, showWarnings = FALSE)
OUT_DIR <- normalizePath(OUT_DIR, winslash = "/", mustWork = TRUE)

# data arrives as columns: {"date": ["2026-10-01", ...], "kg": [71.2, ...]}
as_frame <- function(d) {
  if (is.null(d) || length(d) == 0) return(data.frame())
  cols <- lapply(d, function(col) {
    col[vapply(col, is.null, logical(1))] <- NA
    unlist(col)
  })
  as.data.frame(cols, stringsAsFactors = FALSE, check.names = FALSE)
}

open_device <- function(path, fmt, width, height, scale, bg = "white") {
  px_w <- round(width * scale)
  px_h <- round(height * scale)
  if (fmt == "png") {
    # res = 96 * scale: text and lines are sized as on a 96 dpi screen at any scale
    if (has("ragg")) {
      ragg::agg_png(path, width = px_w, height = px_h, units = "px", res = 96 * scale, background = bg)
    } else {
      grDevices::png(path, width = px_w, height = px_h, units = "px", res = 96 * scale, bg = bg,
                     type = if (isTRUE(capabilities("cairo"))) "cairo" else getOption("bitmapType"))
    }
  } else if (fmt == "svg") {
    if (has("svglite")) svglite::svglite(path, width = width / 96, height = height / 96, bg = bg)
    else grDevices::svg(path, width = width / 96, height = height / 96, bg = bg)
  } else {
    stop("format must be \"png\" or \"svg\"")
  }
  c(px_w, px_h)
}

counter <- 0L
recent <- list()   # tag stem -> files written, newest last

forget_old_files <- function(stem, path) {
  files <- c(recent[[stem]], path)
  if (length(files) > 2) {          # keep the shown image and the one before it
    unlink(files[seq_len(length(files) - 2)])
    files <- utils::tail(files, 2)
  }
  recent[[stem]] <<- files
}

is_string <- function(x) is.character(x) && length(x) == 1 && !is.na(x)
is_positive <- function(x) is.numeric(x) && length(x) == 1 && !is.na(x) && x > 0

invalid <- function(id, message) error_msg(id, -32602, message)

fmt_coord_num <- function(v) {
  format(signif(as.numeric(v), 5), trim = TRUE, scientific = FALSE)
}

scale_kind <- function(sc) {
  if (inherits(sc, "ScaleDiscrete")) "discrete"
  else if (inherits(sc, "ScaleContinuousDate")) "date"
  else if (inherits(sc, "ScaleContinuousDatetime")) "datetime"
  else "continuous"
}

extract_ticks <- function(view_sc, sc) {
  raw_br <- tryCatch(if (!is.null(view_sc) && is.function(view_sc$get_breaks)) view_sc$get_breaks() else NULL,
                     error = function(e) NULL)
  raw_lb <- tryCatch(if (!is.null(view_sc) && is.function(view_sc$get_labels)) view_sc$get_labels() else NULL,
                     error = function(e) NULL)
  if (is.null(raw_br) || is.null(raw_lb) || length(raw_br) == 0) return(list())
  pos <- if (!is.null(attr(raw_br, "pos"))) {
    suppressWarnings(as.numeric(attr(raw_br, "pos")))
  } else if (inherits(sc, "ScaleDiscrete") && !is.null(sc) && is.function(sc$map)) {
    suppressWarnings(as.numeric(sc$map(raw_br)))
  } else {
    suppressWarnings(as.numeric(raw_br))
  }
  lbs <- as.character(raw_lb)
  n <- min(length(pos), length(lbs))
  out <- list()
  for (k in seq_len(n)) {
    if (is.finite(pos[k]) && !is.na(lbs[k]) && nzchar(lbs[k])) {
      out[[length(out) + 1L]] <- list(pos = pos[k], label = lbs[k])
    }
  }
  out
}

axis_val_label <- function(v, kind, ticks) {
  if (identical(kind, "discrete") && length(ticks) > 0) {
    dists <- vapply(ticks, function(tk) abs(tk$pos - v), numeric(1))
    best <- which.min(dists)
    if (length(best) == 1 && dists[best] <= 0.55) return(ticks[[best]]$label)
    fmt_coord_num(v)
  } else if (identical(kind, "date")) {
    format(as.Date(round(as.numeric(v)), origin = "1970-01-01"), "%Y-%m-%d")
  } else if (identical(kind, "datetime")) {
    format(as.POSIXct(as.numeric(v), origin = "1970-01-01", tz = "UTC"), "%Y-%m-%d %H:%M")
  } else {
    fmt_coord_num(v)
  }
}

extract_ggplot_coordmap <- function(b, gt, width, height, dev_h_in, max_items = 400L) {
  grid::grid.force()
  ls_vp <- grid::grid.ls(viewports = TRUE, grobs = FALSE, print = FALSE)
  vp_names <- unique(ls_vp$name[grepl("^panel(\\.|-|$)", ls_vp$name)])
  if (length(vp_names) == 0) return(NULL)
  lay <- b$layout$layout
  if (is.null(lay) || nrow(lay) == 0) return(NULL)
  gt_panels <- gt$layout[grepl("^panel(\\.|-|$)", gt$layout$name), , drop = FALSE]
  u_rows <- sort(unique(gt_panels$t))
  u_cols <- sort(unique(gt_panels$l))
  panels <- list()
  for (i in seq_len(nrow(lay))) {
    panel_idx <- as.integer(lay$PANEL[i])
    vn <- NULL
    if (nrow(gt_panels) == 1L) {
      gp <- gt_panels[1L, , drop = FALSE]
    } else if (nrow(gt_panels) > 1L && all(c("ROW", "COL") %in% names(lay))) {
      gp <- gt_panels[match(gt_panels$t, u_rows) == lay$ROW[i] &
                      match(gt_panels$l, u_cols) == lay$COL[i], , drop = FALSE]
    } else {
      gp <- gt_panels[0, , drop = FALSE]
    }
    if (nrow(gp) >= 1L) {
      exact_vp <- sprintf("%s.%d-%d-%d-%d", gp$name[1L], gp$t[1L], gp$l[1L], gp$b[1L], gp$r[1L])
      if (exact_vp %in% vp_names) {
        vn <- exact_vp
      } else {
        cand <- vp_names[startsWith(vp_names, paste0(gp$name[1L], "."))]
        if (length(cand) >= 1L) vn <- cand[1L]
      }
    }
    if (is.null(vn) && i <= length(vp_names)) vn <- vp_names[i]
    if (is.null(vn)) next

    vp_loc <- tryCatch({
      grid::seekViewport(vn)
      on.exit(grid::upViewport(0), add = TRUE)
      l0 <- grid::deviceLoc(grid::unit(0, "npc"), grid::unit(0, "npc"), valueOnly = TRUE)
      l1 <- grid::deviceLoc(grid::unit(1, "npc"), grid::unit(1, "npc"), valueOnly = TRUE)
      list(l0 = l0, l1 = l1)
    }, error = function(e) NULL)
    if (is.null(vp_loc)) next

    left <- min(as.numeric(vp_loc$l0$x), as.numeric(vp_loc$l1$x)) * 96
    right <- max(as.numeric(vp_loc$l0$x), as.numeric(vp_loc$l1$x)) * 96
    top <- min(dev_h_in - as.numeric(vp_loc$l1$y), dev_h_in - as.numeric(vp_loc$l0$y)) * 96
    bottom <- max(dev_h_in - as.numeric(vp_loc$l1$y), dev_h_in - as.numeric(vp_loc$l0$y)) * 96
    if (!all(is.finite(c(left, right, top, bottom))) || right <= left || bottom <= top) next

    pp <- b$layout$panel_params[[panel_idx]]
    x_range <- as.numeric(pp$x.range %||% pp$x$continuous_range)
    y_range <- as.numeric(pp$y.range %||% pp$y$continuous_range)
    if (length(x_range) != 2L || length(y_range) != 2L ||
        !all(is.finite(c(x_range, y_range))) ||
        x_range[2L] == x_range[1L] || y_range[2L] == y_range[1L]) next

    sx_idx <- if ("SCALE_X" %in% names(lay)) as.integer(lay$SCALE_X[i]) else 1L
    sy_idx <- if ("SCALE_Y" %in% names(lay)) as.integer(lay$SCALE_Y[i]) else 1L
    sx <- if (length(b$layout$panel_scales_x) >= sx_idx) b$layout$panel_scales_x[[sx_idx]] else pp$x$scale
    sy <- if (length(b$layout$panel_scales_y) >= sy_idx) b$layout$panel_scales_y[[sy_idx]] else pp$y$scale
    x_kind <- scale_kind(sx)
    y_kind <- scale_kind(sy)
    x_ticks <- extract_ticks(pp$x, sx)
    y_ticks <- extract_ticks(pp$y, sy)

    map_x <- function(v) left + ((v - x_range[1L]) / (x_range[2L] - x_range[1L])) * (right - left)
    map_y <- function(v) bottom - ((v - y_range[1L]) / (y_range[2L] - y_range[1L])) * (bottom - top)

    items <- list()
    seen_pts <- new.env(hash = TRUE, parent = emptyenv())
    for (ld in b$data) {
      if (length(items) >= max_items) break
      if (is.null(ld) || nrow(ld) == 0L || !("PANEL" %in% names(ld))) next
      rows <- ld[as.integer(ld$PANEL) == panel_idx, , drop = FALSE]
      if (nrow(rows) == 0L) next
      is_rect <- all(c("xmin", "xmax", "ymin", "ymax") %in% names(rows))
      is_hist_bin <- is_rect && ("ncount" %in% names(rows))
      if (is_rect) {
        n_rows <- nrow(rows)
        for (r in seq_len(n_rows)) {
          if (length(items) >= max_items) break
          x0 <- as.numeric(rows$xmin[r]); x1 <- as.numeric(rows$xmax[r])
          y0 <- as.numeric(rows$ymin[r]); y1 <- as.numeric(rows$ymax[r])
          if (!all(is.finite(c(x0, x1, y0, y1)))) next
          if (is_hist_bin && y1 == y0) next
          cx <- if ("x" %in% names(rows) && is.finite(rows$x[r])) as.numeric(rows$x[r]) else 0.5 * (x0 + x1)
          cy <- if ("y" %in% names(rows) && is.finite(rows$y[r])) as.numeric(rows$y[r]) else y1
          bleft <- min(map_x(x0), map_x(x1))
          bright <- max(map_x(x0), map_x(x1))
          btop <- min(map_y(y0), map_y(y1))
          bbottom <- max(map_y(y0), map_y(y1))
          lbl <- if (identical(x_kind, "discrete")) {
            axis_val_label(cx, x_kind, x_ticks)
          } else {
            paste0("[", axis_val_label(x0, x_kind, x_ticks), ", ", axis_val_label(x1, x_kind, x_ticks), "]")
          }
          idx <- length(items) + 1L
          items[[idx]] <- list(index = idx, kind = "bar",
                               x = cx, y = cy,
                               xmin = x0, xmax = x1, ymin = y0, ymax = y1,
                               bbox = list(left = bleft, right = bright, top = btop, bottom = bbottom),
                               label = lbl)
        }
      } else if (all(c("x", "y") %in% names(rows))) {
        n_rows <- nrow(rows)
        for (r in seq_len(n_rows)) {
          if (length(items) >= max_items) break
          xv <- as.numeric(rows$x[r]); yv <- as.numeric(rows$y[r])
          if (!is.finite(xv) || !is.finite(yv)) next
          pt_key <- sprintf("%.9g:%.9g", xv, yv)
          if (exists(pt_key, envir = seen_pts, inherits = FALSE)) next
          assign(pt_key, TRUE, envir = seen_pts)
          idx <- length(items) + 1L
          items[[idx]] <- list(index = idx, kind = "point",
                               x = xv, y = yv,
                               px = map_x(xv), py = map_y(yv),
                               label = axis_val_label(xv, x_kind, x_ticks))
        }
      }
    }

    panels[[length(panels) + 1L]] <- list(
      panel = panel_idx,
      bbox = list(left = left, right = right, top = top, bottom = bottom),
      domain = list(x = I(as.numeric(x_range)), y = I(as.numeric(y_range))),
      axes = list(x = list(kind = x_kind, ticks = x_ticks),
                  y = list(kind = y_kind, ticks = y_ticks)),
      items = items
    )
  }
  if (length(panels) == 0L) NULL else list(width = width, height = height, panels = panels)
}

base_ticks <- function(vals) {
  vals <- vals[is.finite(vals)]
  out <- list()
  for (v in vals) out[[length(out) + 1L]] <- list(pos = as.numeric(v), label = fmt_coord_num(v))
  out
}

extract_base_coordmap <- function(width, height) {
  usr <- graphics::par("usr")
  plt <- graphics::par("plt")
  if (length(usr) != 4L || length(plt) != 4L || !all(is.finite(c(usr, plt))) ||
      plt[2L] <= plt[1L] || plt[4L] <= plt[3L] ||
      usr[2L] == usr[1L] || usr[4L] == usr[3L]) return(NULL)
  left <- plt[1L] * width
  right <- plt[2L] * width
  top <- (1 - plt[4L]) * height
  bottom <- (1 - plt[3L]) * height
  xt <- tryCatch(graphics::axTicks(1), error = function(e) numeric())
  yt <- tryCatch(graphics::axTicks(2), error = function(e) numeric())
  list(width = width,
       height = height,
       panels = list(list(
         panel = 1L,
         bbox = list(left = left, right = right, top = top, bottom = bottom),
         domain = list(x = I(as.numeric(c(usr[1L], usr[2L]))),
                       y = I(as.numeric(c(usr[3L], usr[4L])))),
         axes = list(x = list(kind = "continuous", ticks = base_ticks(xt)),
                     y = list(kind = "continuous", ticks = base_ticks(yt))),
         items = list()
       )))
}

render <- function(id, p) {
  if (!is.list(p)) return(invalid(id, "params must be an object"))
  name <- p$plot
  if (!is_string(name)) return(invalid(id, "params.plot must be the name of a plot (a string)"))
  f <- PLOTS[[name]]
  if (is.null(f)) {
    return(error_msg(id, -32602, paste0("unknown plot '", name, "'"), list(plots = I(as.character(sort(names(PLOTS)))))))
  }
  for (k in c("width", "height", "scale")) {
    if (!is.null(p[[k]]) && !is_positive(p[[k]])) return(invalid(id, paste0("params.", k, " must be a positive number")))
  }
  if (!is.null(p$format) && !is_string(p$format)) return(invalid(id, "params.format must be \"png\" or \"svg\""))
  if (!is.null(p$tag) && !is_string(p$tag)) return(invalid(id, "params.tag must be a string"))
  if (!is.null(p$background) && !is_string(p$background)) return(invalid(id, "params.background must be a string"))
  width <- as.numeric(p$width %||% 640)
  height <- as.numeric(p$height %||% 400)
  scale <- as.numeric(p$scale %||% 1)
  fmt <- p$format %||% "png"
  bg <- if (is_string(p$background)) {
    p$background
  } else if (is.list(p$options) && is_string(p$options$bg)) {
    p$options$bg
  } else if (is.list(p$options) && identical(p$options$theme, "dark")) {
    "#161B22"
  } else {
    "white"
  }
  stem <- gsub("[^A-Za-z0-9_-]", "_", sub("-[0-9]+$", "", p$tag %||% name))
  counter <<- counter + 1L
  path <- file.path(OUT_DIR, sprintf("%s-%d-%d.%s", stem, Sys.getpid(), counter, fmt))
  started <- proc.time()[["elapsed"]]
  px <- NULL
  coordmap <- NULL
  console <- character()
  failure <- tryCatch({
    console <- utils::capture.output({
      px <- open_device(path, fmt, width, height, scale, bg)
      dev_h_in <- if (fmt == "png") px[2L] / (96 * scale) else height / 96
      tryCatch({
        plot <- f(as_frame(p$data), p$options %||% list())
        if (inherits(plot, "patchwork")) {
          print(plot)
        } else if (inherits(plot, c("ggplot", "gg")) && has("ggplot2")) {
          b <- ggplot2::ggplot_build(plot)
          gt <- ggplot2::ggplot_gtable(b)
          grid::grid.newpage()
          grid::grid.draw(gt)
          coordmap <- tryCatch(extract_ggplot_coordmap(b, gt, width, height, dev_h_in),
                               error = function(e) NULL)
        } else {
          if (inherits(plot, c("ggplot", "gg"))) print(plot)
          coordmap <- tryCatch(extract_base_coordmap(width, height),
                               error = function(e) NULL)
        }
      }, finally = grDevices::dev.off())
      invisible(NULL)   # nothing visible, so capture.output prints nothing after dev.off()
    })
    NULL
  }, error = function(e) e)
  if (length(console)) message(paste(console, collapse = "\n"))
  if (!is.null(failure)) {
    unlink(path)
    return(error_msg(id, -32050, conditionMessage(failure), list(plot = name)))
  }
  forget_old_files(stem, path)
  res <- list(path = normalizePath(path, winslash = "/"),
              width_px = px[1], height_px = px[2], format = fmt,
              ms = round(1000 * (proc.time()[["elapsed"]] - started)),
              coordmap = coordmap)
  result_msg(id, res)
}

WIDGET_BRIDGE_HTML <- paste(
  "<style id=\"cloview-widget-style\">html, body { margin: 0; padding: 0; overflow: hidden; }</style>",
  "<script id=\"cloview-widget-bridge\">",
  "(function() {",
  "  var w = window;",
  "  var q = w.__cloviewQueue = w.__cloviewQueue || [];",
  "  var c = w.cloview = w.cloview || {};",
  "  c._listeners = Array.isArray(c._listeners) ? c._listeners : [];",
  "  if (typeof c.postMessage !== 'function') {",
  "    c.postMessage = function(payload) {",
  "      var json = JSON.stringify(payload === undefined ? null : payload);",
  "      if (w.__cloviewHost && typeof w.__cloviewHost.postMessage === 'function') {",
  "        w.__cloviewHost.postMessage(json);",
  "      } else if (w.chrome && w.chrome.webview && typeof w.chrome.webview.postMessage === 'function') {",
  "        w.chrome.webview.postMessage(json);",
  "      } else {",
  "        q.push(json);",
  "      }",
  "    };",
  "  }",
  "  if (typeof c.onHostData !== 'function') {",
  "    c.onHostData = function(fn) {",
  "      if (typeof fn === 'function') {",
  "        c._listeners.push(fn);",
  "        if (c.hostData !== undefined) {",
  "          try { fn(c.hostData); } catch (e) {}",
  "        }",
  "      }",
  "    };",
  "  }",
  "  if (typeof c._deliverHostData !== 'function') {",
  "    c._deliverHostData = function(data) {",
  "      c.hostData = data;",
  "      var ls = c._listeners ? c._listeners.slice() : [];",
  "      for (var i = 0; i < ls.length; i++) {",
  "        try { ls[i](data); } catch (e) {}",
  "      }",
  "      if (typeof c._onHostData === 'function') {",
  "        try { c._onHostData(data); } catch (e) {}",
  "      }",
  "      try {",
  "        w.dispatchEvent(new CustomEvent('cloview:host-data', {detail: data}));",
  "      } catch (e) {}",
  "    };",
  "  }",
  "  w.cloviewSend = function(msg) {",
  "    if (w.cloview && typeof w.cloview.postMessage === 'function') {",
  "      w.cloview.postMessage(msg);",
  "    }",
  "  };",
  "  function extractPlotlyPoints(ev) {",
  "    var raw = (ev && Array.isArray(ev.points)) ? ev.points : [];",
  "    var pts = [], keys = [], seen = {};",
  "    for (var i = 0; i < raw.length; i++) {",
  "      var p = raw[i] || {};",
  "      var k = (p.customdata !== undefined && p.customdata !== null) ? p.customdata :",
  "              (p.id !== undefined ? p.id : p.x);",
  "      if (Array.isArray(k) && k.length === 1) k = k[0];",
  "      if (k !== undefined && k !== null) {",
  "        var ks = String(k);",
  "        if (!seen[ks]) { seen[ks] = true; keys.push(k); }",
  "      }",
  "      pts.push({",
  "        curve: p.curveNumber,",
  "        point: (p.pointNumber !== undefined ? p.pointNumber : p.pointIndex),",
  "        x: p.x,",
  "        y: p.y,",
  "        key: k",
  "      });",
  "    }",
  "    return {points: pts, keys: keys};",
  "  }",
  "  function hookPlotly(el) {",
  "    if (!el || el.__cloviewPlotlyHooked || typeof el.on !== 'function') return;",
  "    el.__cloviewPlotlyHooked = true;",
  "    el.on('plotly_selected', function(ev) {",
  "      var info = extractPlotlyPoints(ev);",
  "      w.cloviewSend({",
  "        source: 'plotly',",
  "        kind: info.points.length ? 'brush' : 'clear',",
  "        x_range: (ev && ev.range && ev.range.x) ? ev.range.x : null,",
  "        y_range: (ev && ev.range && ev.range.y) ? ev.range.y : null,",
  "        keys: info.keys,",
  "        points: info.points",
  "      });",
  "    });",
  "    el.on('plotly_click', function(ev) {",
  "      var info = extractPlotlyPoints(ev);",
  "      w.cloviewSend({",
  "        source: 'plotly',",
  "        kind: 'click',",
  "        keys: info.keys,",
  "        points: info.points",
  "      });",
  "    });",
  "    el.on('plotly_deselect', function() {",
  "      w.cloviewSend({source: 'plotly', kind: 'clear', keys: [], points: []});",
  "    });",
  "    w.cloview.onHostData(function(d) {",
  "      if (d && d.clear_selection && w.Plotly && typeof w.Plotly.restyle === 'function') {",
  "        try { w.Plotly.restyle(el, {selectedpoints: [null]}); } catch (e) {}",
  "      }",
  "    });",
  "  }",
  "  function hookGirafe(el) {",
  "    if (!el || el.__cloviewGirafeHooked) return;",
  "    var svg = el.querySelector('svg');",
  "    if (!svg) return;",
  "    el.__cloviewGirafeHooked = true;",
  "    var lastSig = '';",
  "    function findSelectClass() {",
  "      var styles = el.querySelectorAll('style');",
  "      for (var i = 0; i < styles.length; i++) {",
  "        var m = (styles[i].textContent || '').match(/\\.(select_data_[A-Za-z0-9_-]+)/);",
  "        if (m) return m[1];",
  "      }",
  "      return 'cloview-selected';",
  "    }",
  "    function readSelected() {",
  "      var nodes = el.querySelectorAll('svg [data-id]');",
  "      var out = [], seen = {};",
  "      for (var i = 0; i < nodes.length; i++) {",
  "        var cls = nodes[i].getAttribute('class') || '';",
  "        if (/\\b(select_data_|selected|cloview-selected)/i.test(cls)) {",
  "          var id = nodes[i].getAttribute('data-id');",
  "          if (id !== null && !seen[id]) { seen[id] = true; out.push(id); }",
  "        }",
  "      }",
  "      return out;",
  "    }",
  "    function emitSelection(clickedId) {",
  "      if (el.__cloviewSyncing) return;",
  "      var sel = readSelected();",
  "      var sig = JSON.stringify({c: clickedId, s: sel});",
  "      if (sig !== lastSig) {",
  "        lastSig = sig;",
  "        w.cloviewSend({",
  "          source: 'ggiraph',",
  "          kind: 'select',",
  "          clicked: clickedId,",
  "          selected: sel",
  "        });",
  "      }",
  "    }",
  "    el.addEventListener('click', function(ev) {",
  "      var t = ev.target;",
  "      var hit = null;",
  "      while (t && t !== el) {",
  "        if (t.getAttribute && t.getAttribute('data-id') !== null) { hit = t; break; }",
  "        t = t.parentNode;",
  "      }",
  "      var clickedId = hit ? hit.getAttribute('data-id') : null;",
  "      setTimeout(function() { emitSelection(clickedId); }, 0);",
  "    }, false);",
  "    if (typeof MutationObserver === 'function') {",
  "      var timer = null;",
  "      var mo = new MutationObserver(function() {",
  "        if (el.__cloviewSyncing) return;",
  "        if (timer) clearTimeout(timer);",
  "        timer = setTimeout(function() { emitSelection(null); }, 15);",
  "      });",
  "      mo.observe(svg, {attributes: true, subtree: true, attributeFilter: ['class']});",
  "    }",
  "    w.cloview.onHostData(function(d) {",
  "      if (!d || (!d.clear_selection && !Array.isArray(d.selected))) return;",
  "      var want = d.clear_selection ? [] : d.selected.map(String);",
  "      var wantSet = {};",
  "      for (var i = 0; i < want.length; i++) wantSet[want[i]] = true;",
  "      var selCls = findSelectClass();",
  "      var nodes = el.querySelectorAll('svg [data-id]');",
  "      el.__cloviewSyncing = true;",
  "      try {",
  "        for (var j = 0; j < nodes.length; j++) {",
  "          var node = nodes[j];",
  "          var id = String(node.getAttribute('data-id'));",
  "          var cur = (node.getAttribute('class') || '').split(/\\s+/).filter(Boolean);",
  "          var filtered = cur.filter(function(cn) { return cn !== selCls && cn !== 'cloview-selected'; });",
  "          if (wantSet[id]) filtered.push(selCls);",
  "          node.setAttribute('class', filtered.join(' '));",
  "        }",
  "        lastSig = JSON.stringify({c: null, s: readSelected()});",
  "      } finally {",
  "        el.__cloviewSyncing = false;",
  "      }",
  "    });",
  "  }",
  "  function scanWidgets() {",
  "    var pNodes = document.querySelectorAll('.plotly.html-widget');",
  "    for (var i = 0; i < pNodes.length; i++) hookPlotly(pNodes[i]);",
  "    var gNodes = document.querySelectorAll('.girafe');",
  "    for (var j = 0; j < gNodes.length; j++) hookGirafe(gNodes[j]);",
  "  }",
  "  if (w.HTMLWidgets && typeof w.HTMLWidgets.addPostRenderHandler === 'function') {",
  "    w.HTMLWidgets.addPostRenderHandler(scanWidgets);",
  "  }",
  "  if (document.readyState === 'loading') {",
  "    document.addEventListener('DOMContentLoaded', scanWidgets);",
  "  } else {",
  "    scanWidgets();",
  "  }",
  "  w.addEventListener('load', function() {",
  "    scanWidgets();",
  "    setTimeout(scanWidgets, 50);",
  "    setTimeout(scanWidgets, 250);",
  "  });",
  "  if (typeof MutationObserver === 'function' && document.documentElement) {",
  "    var rootMo = new MutationObserver(scanWidgets);",
  "    rootMo.observe(document.documentElement, {childList: true, subtree: true});",
  "  }",
  "})();",
  "</script>",
  sep = "\n"
)

inject_widget_bridge <- function(path) {
  lines <- readLines(path, warn = FALSE, encoding = "UTF-8")
  idx <- utils::tail(grep("</body>", lines, ignore.case = TRUE), 1L)
  if (length(idx) == 1L) {
    lines[idx] <- sub("</body>", paste0(WIDGET_BRIDGE_HTML, "\n</body>"), lines[idx], ignore.case = TRUE)
  } else {
    lines <- c(lines, WIDGET_BRIDGE_HTML)
  }
  con <- base::file(path, open = "wb")
  on.exit(close(con), add = TRUE)
  writeLines(enc2utf8(lines), con = con, useBytes = TRUE)
}

render_widget <- function(id, p) {
  if (!is.list(p)) return(invalid(id, "params must be an object"))
  name <- p$widget
  if (!is_string(name)) return(invalid(id, "params.widget must be the name of a widget (a string)"))
  f <- WIDGETS[[name]]
  if (is.null(f)) {
    return(error_msg(id, -32602, paste0("unknown widget '", name, "'"),
                     list(widgets = I(as.character(sort(names(WIDGETS)))))))
  }
  for (k in c("width", "height")) {
    if (!is.null(p[[k]]) && !is_positive(p[[k]])) return(invalid(id, paste0("params.", k, " must be a positive number")))
  }
  if (!is.null(p$tag) && !is_string(p$tag)) return(invalid(id, "params.tag must be a string"))
  if (!is.null(p$background) && !is_string(p$background)) return(invalid(id, "params.background must be a string"))
  if (!has("htmlwidgets")) {
    return(error_msg(id, -32051, "the htmlwidgets package is required for widget/render", list(widget = name)))
  }
  width <- as.numeric(p$width %||% 640)
  height <- as.numeric(p$height %||% 400)
  bg <- if (is_string(p$background)) {
    p$background
  } else if (is.list(p$options) && is_string(p$options$bg)) {
    p$options$bg
  } else if (is.list(p$options) && identical(p$options$theme, "dark")) {
    "#161B22"
  } else {
    "white"
  }
  stem <- gsub("[^A-Za-z0-9_-]", "_", sub("-[0-9]+$", "", p$tag %||% name))
  counter <<- counter + 1L
  path <- file.path(OUT_DIR, sprintf("widget-%s-%d-%d.html", stem, Sys.getpid(), counter))
  started <- proc.time()[["elapsed"]]
  console <- character()
  failure <- tryCatch({
    console <- utils::capture.output({
      w <- f(as_frame(p$data), p$options %||% list())
      if (!inherits(w, "htmlwidget")) {
        stop("widget function did not return an htmlwidget")
      }
      if (is.null(w$sizingPolicy)) w$sizingPolicy <- htmlwidgets::sizingPolicy()
      w$sizingPolicy$padding <- 0
      if (is.null(w$sizingPolicy$browser)) w$sizingPolicy$browser <- list()
      w$sizingPolicy$browser$fill <- TRUE
      w$sizingPolicy$browser$padding <- 0
      if (is.null(w$width)) w$width <- width
      if (is.null(w$height)) w$height <- height
      if (inherits(w, "girafe") && !is.null(w$x$settings$select) && isTRUE(w$x$settings$select$only_shiny)) {
        w$x$settings$select$only_shiny <- FALSE
      }
      htmlwidgets::saveWidget(w, file = path, selfcontained = FALSE, libdir = "lib", background = bg)
      inject_widget_bridge(path)
      invisible(NULL)
    })
    NULL
  }, error = function(e) e)
  if (length(console)) message(paste(console, collapse = "\n"))
  if (!is.null(failure)) {
    unlink(path)
    return(error_msg(id, -32050, conditionMessage(failure), list(widget = name)))
  }
  forget_old_files(paste0("widget-", stem), path)
  res <- list(path = normalizePath(path, winslash = "/"),
              widget = name,
              format = "html",
              width = width,
              height = height,
              ms = round(1000 * (proc.time()[["elapsed"]] - started)))
  result_msg(id, res)
}

# ---------------------------------------------------------------------------
# main loop

args <- commandArgs(trailingOnly = TRUE)
load_plots(if (length(args)) args else file.path(script_dir(), "plots.R"))

repeat {
  line <- read_message_line()
  if (length(line) == 0) break                      # EOF: the GUI is gone
  if (!nzchar(trimws(line))) next
  msg <- tryCatch(jsonlite::fromJSON(line, simplifyVector = FALSE), error = function(e) NULL)
  if (!is.list(msg) || is.null(names(msg))) {
    send(error_msg(NULL, -32700, "parse error"))
    next
  }
  method <- msg$method
  if (is.null(method)) next                         # a response: this backend sends no requests
  id <- msg$id
  if (is.null(id)) next                             # notifications ($/cancel, ...) need no answer
  params <- msg$params %||% list()
  if (identical(method, "$/initialize")) {
    send(result_msg(id, list(protocol = PROTOCOL, name = "cloview-r", version = VERSION,
                             methods = I(c("plot/render", "plot/list", "widget/render", "widget/list")),
                             r = R.version.string,
                             packages = list(ggplot2 = has("ggplot2"), ragg = has("ragg"),
                                             svglite = has("svglite"), htmlwidgets = has("htmlwidgets"),
                                             plotly = has("plotly"), ggiraph = has("ggiraph")))))
  } else if (identical(method, "$/ping")) {
    send(result_msg(id, "pong"))
  } else if (identical(method, "$/shutdown")) {
    send(result_msg(id, NULL))
    break
  } else if (identical(method, "plot/list")) {
    send(result_msg(id, I(as.character(sort(names(PLOTS))))))
  } else if (identical(method, "plot/render")) {
    # rule 2 holds even for a bug here: an unexpected R error is an answer, not an exit
    send(tryCatch(render(id, params),
                  error = function(e) error_msg(id, -32603, paste("internal error:", conditionMessage(e)))))
  } else if (identical(method, "widget/list")) {
    send(result_msg(id, I(as.character(sort(names(WIDGETS))))))
  } else if (identical(method, "widget/render")) {
    send(tryCatch(render_widget(id, params),
                  error = function(e) error_msg(id, -32603, paste("internal error:", conditionMessage(e)))))
  } else {
    send(error_msg(id, -32601, paste("unknown method", method)))
  }
}
close(input)
quit(save = "no", status = 0)
