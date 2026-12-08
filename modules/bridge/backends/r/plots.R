# Example plots for the cloview R backend (backend.R loads every function named
# plot_<name> from this file). A plot function gets the request's data as a data frame
# and its options as a list, and draws on the device backend.R has opened: return a
# ggplot (backend.R prints it) or draw with base graphics.
#
#   {:r/plot {:id :weight-trend :plot "weight_trend"
#             :data {:date ["2026-10-01" "2026-10-08"] :kg [71.2 70.8]}
#             :options {:colour "#3367D6"}}}

plot_weight_trend <- function(data, options) {
  data$date <- as.Date(data$date)
  colour <- options$colour %||% "#3367D6"
  if (requireNamespace("ggplot2", quietly = TRUE)) {
    ggplot2::ggplot(data, ggplot2::aes(x = date, y = kg)) +
      ggplot2::geom_line(colour = colour, linewidth = 0.8) +
      ggplot2::geom_point(colour = colour, size = 1.6) +
      ggplot2::labs(x = NULL, y = "kg") +
      ggplot2::theme_minimal(base_size = 12)
  } else {
    graphics::plot(data$date, data$kg, type = "o", col = colour, pch = 16, xlab = "", ylab = "kg")
  }
}

plot_histogram <- function(data, options) {
  values <- data[[options$column %||% names(data)[1]]]
  if (requireNamespace("ggplot2", quietly = TRUE)) {
    ggplot2::ggplot(data.frame(v = values), ggplot2::aes(x = v)) +
      ggplot2::geom_histogram(bins = options$bins %||% 20, fill = "#3367D6", colour = "white") +
      ggplot2::labs(x = options$label %||% NULL, y = NULL) +
      ggplot2::theme_minimal(base_size = 12)
  } else {
    graphics::hist(values, breaks = options$bins %||% 20, col = "#3367D6", border = "white",
                   main = "", xlab = options$label %||% "")
  }
}

plot_category_bars <- function(data, options) {
  cat_col <- options$x %||% names(data)[1]
  val_col <- options$y %||% names(data)[2]
  cats <- as.character(data[[cat_col]])
  vals <- as.numeric(data[[val_col]])
  fill <- options$fill %||% options$colour %||% "#0F6CBD"
  df <- data.frame(category = factor(cats, levels = unique(cats)),
                   value = vals,
                   stringsAsFactors = FALSE)
  if (requireNamespace("ggplot2", quietly = TRUE)) {
    ggplot2::ggplot(df, ggplot2::aes(x = category, y = value)) +
      ggplot2::geom_col(fill = fill, width = 0.68) +
      ggplot2::labs(x = options$x_label %||% NULL, y = options$y_label %||% NULL) +
      ggplot2::theme_minimal(base_size = 12)
  } else {
    graphics::barplot(vals, names.arg = cats, col = fill, border = NA,
                      xlab = options$x_label %||% "", ylab = options$y_label %||% "")
  }
}

widget_plotly_bars <- function(data, options) {
  if (!requireNamespace("plotly", quietly = TRUE)) {
    stop("the plotly package is required for widget_plotly_bars")
  }
  cat_col <- options$x %||% names(data)[1]
  val_col <- options$y %||% names(data)[2]
  cats <- as.character(data[[cat_col]])
  vals <- as.numeric(data[[val_col]])
  fill <- options$fill %||% options$colour %||% "#0F6CBD"
  df <- data.frame(category = factor(cats, levels = unique(cats)),
                   value = vals,
                   key = cats,
                   stringsAsFactors = FALSE)
  p <- plotly::plot_ly(df,
                       x = ~category,
                       y = ~value,
                       customdata = ~key,
                       type = "bar",
                       marker = list(color = fill))
  p <- plotly::layout(p,
                      dragmode = options$dragmode %||% "select",
                      xaxis = list(title = options$x_label %||% ""),
                      yaxis = list(title = options$y_label %||% ""),
                      margin = list(l = 48, r = 16, t = 24, b = 40))
  plotly::config(p, displaylogo = FALSE)
}

widget_girafe_bars <- function(data, options) {
  if (!requireNamespace("ggplot2", quietly = TRUE) || !requireNamespace("ggiraph", quietly = TRUE)) {
    stop("the ggplot2 and ggiraph packages are required for widget_girafe_bars")
  }
  cat_col <- options$x %||% names(data)[1]
  val_col <- options$y %||% names(data)[2]
  cats <- as.character(data[[cat_col]])
  vals <- as.numeric(data[[val_col]])
  fill <- options$fill %||% options$colour %||% "#0F6CBD"
  df <- data.frame(category = factor(cats, levels = unique(cats)),
                   value = vals,
                   tip = paste0(cats, ": ", vals),
                   data_id = cats,
                   stringsAsFactors = FALSE)
  g <- ggplot2::ggplot(df, ggplot2::aes(x = category, y = value)) +
    ggiraph::geom_col_interactive(ggplot2::aes(tooltip = tip, data_id = data_id),
                                  fill = fill, width = 0.68) +
    ggplot2::labs(x = options$x_label %||% NULL, y = options$y_label %||% NULL) +
    ggplot2::theme_minimal(base_size = 12)
  ggiraph::girafe(
    ggobj = g,
    width_svg = as.numeric(options$width_svg %||% 6.67),
    height_svg = as.numeric(options$height_svg %||% 4.0),
    options = list(
      ggiraph::opts_selection(type = options$selection_type %||% "multiple",
                              only_shiny = FALSE),
      ggiraph::opts_sizing(rescale = TRUE, width = 1)
    )
  )
}
