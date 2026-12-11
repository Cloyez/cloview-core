;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.core.i18n
  "Pure .cljc multi-language (i18n) engine for Cloview applications and composites.

  Features:
    - BCP 47 locale normalization (`normalize-locale`) and deterministic parent fallback
      chains (`fallback-chain`, e.g. `:zh-Hant-HK` -> `[:zh-Hant-HK :zh-Hant :en]`);
    - Neutral self-named script labels (`default-locale-options`, `locale-label`);
    - Entry-major and locale-major catalog normalization (`make-catalog`, `merge-catalogs`);
    - Safe `{placeholder}` string interpolation (`interpolate`) without regex hazards;
    - Dynamic `*locale*` binding, view translators (`t`, `tr`), store helpers (`locale`,
      `effective-locale`, `set-locale-in-db`, `handlers`), and built-in translations for
      Cloview's composite controls across `:en`, `:zh-Hant`, and `:zh-Hans`."
  (:require [clojure.string :as str]
            [cloview.core.store :as st]
            [cloview.core.text :as text]))

;; ---------------------------------------------------------------------------
;; Defaults & neutral self-named locale labels

(def default-locale
  "Default fallback locale keyword."
  :en)

(def ^:dynamic *locale*
  "Active locale bound during view normalization and rendering."
  :en)

(def default-locale-options
  "Default neutral self-named script options for `:cloview/locale-switcher`."
  [{:id :en :label "English"}
   {:id :zh-Hant :label "繁體中文"}
   {:id :zh-Hans :label "简体中文"}])

(def ^:private self-named-labels
  {:en "English"
   :zh-Hant "繁體中文"
   :zh-Hans "简体中文"
   :fr "Français"
   :de "Deutsch"
   :ja "日本語"
   :ko "한국어"})

;; ---------------------------------------------------------------------------
;; BCP 47 normalization & fallback chains

(def ^:private locale-aliases
  {"en" :en
   "en-us" :en-US
   "en-gb" :en-GB
   "zh-hant" :zh-Hant
   "zh-hk" :zh-Hant
   "zh-tw" :zh-Hant
   "zh-mo" :zh-Hant
   "zh-cht" :zh-Hant
   "zh-hant-hk" :zh-Hant-HK
   "zh-hant-tw" :zh-Hant-TW
   "zh-hant-mo" :zh-Hant-MO
   "zh-hans" :zh-Hans
   "zh" :zh-Hans
   "zh-cn" :zh-Hans
   "zh-sg" :zh-Hans
   "zh-chs" :zh-Hans
   "zh-hans-cn" :zh-Hans-CN
   "zh-hans-sg" :zh-Hans-SG})

(defn- ascii-alpha? [s]
  (boolean (re-matches #"[a-z]+" s)))

(defn- ascii-digits? [s]
  (boolean (re-matches #"[0-9]+" s)))

(defn- format-subtag [idx part]
  (let [n (count part)]
    (cond
      (zero? idx) part
      (and (= 4 n) (ascii-alpha? part))
      (str (text/ascii-upper (subs part 0 1)) (subs part 1))

      (or (and (= 2 n) (ascii-alpha? part))
          (and (= 3 n) (ascii-digits? part)))
      (text/ascii-upper part)

      :else part)))

(defn- raw-tag-str [x]
  (cond
    (nil? x) ""
    (keyword? x) (if-some [ns-p (namespace x)]
                   (str ns-p "-" (name x))
                   (name x))
    :else (str x)))

(defn normalize-locale
  "Normalize `x` (keyword, string, or nil) to a canonical BCP 47 locale keyword:
    nil / \"\"         -> :en
    \"en-us\"          -> :en-US
    \"zh-hk\" / \"zh-tw\" / \"zh-hant\" -> :zh-Hant
    \"zh\" / \"zh-cn\" / \"zh-hans\"    -> :zh-Hans
    \"zh-hant-hk\"     -> :zh-Hant-HK
    \"fr-ca\"          -> :fr-CA"
  [x]
  (let [cleaned (-> (raw-tag-str x)
                    str/trim
                    (str/replace "_" "-")
                    text/ascii-lower)]
    (if (str/blank? cleaned)
      default-locale
      (or (get locale-aliases cleaned)
          (let [parts (vec (remove str/blank? (str/split cleaned #"-")))]
            (if (empty? parts)
              default-locale
              (keyword (str/join "-" (map-indexed format-subtag parts)))))))))

(defn- parent-locale-kw [loc-kw]
  (let [s (name loc-kw)
        idx (str/last-index-of s "-")]
    (when (and idx (pos? idx))
      (let [prefix (subs s 0 idx)]
        ;; Keep :zh-Hant and :zh-Hans distinct rather than collapsing to bare "zh" (:zh-Hans)
        (when-not (= "zh" prefix)
          (normalize-locale prefix))))))

(defn fallback-chain
  "Deterministic deduplicated vector walking from `loc` through script/language parents
  to `fallback-default` (`:en` when omitted):
    (fallback-chain :zh-Hant-HK) -> [:zh-Hant-HK :zh-Hant :en]
    (fallback-chain :zh-Hant)    -> [:zh-Hant :en]
    (fallback-chain :fr-CA)      -> [:fr-CA :fr :en]
    (fallback-chain :en)         -> [:en]"
  ([loc]
   (fallback-chain loc default-locale))
  ([loc fallback-default]
   (let [start (normalize-locale loc)
         fb (when (some? fallback-default) (normalize-locale fallback-default))]
     (loop [cur start
            acc []
            seen #{}]
       (if (nil? cur)
         (if (and (some? fb) (not (contains? seen fb)))
           (conj acc fb)
           acc)
         (let [acc' (if (contains? seen cur) acc (conj acc cur))
               seen' (conj seen cur)]
           (recur (parent-locale-kw cur) acc' seen')))))))

(defn locale-label
  "Neutral self-named display label for `loc`."
  [loc]
  (let [norm (normalize-locale loc)]
    (or (get self-named-labels norm)
        (name norm))))

;; ---------------------------------------------------------------------------
;; Catalog normalization, merge & interpolation

(def ^:private known-bare-locale-tags
  #{"en" "zh" "fr" "de" "ja" "ko" "es" "pt" "it" "ru" "ar" "nl" "sv" "da" "fi"
    "nb" "nn" "pl" "cs" "sk" "hu" "ro" "bg" "el" "tr" "uk" "he" "hi" "th" "vi"
    "ms" "yue"})

(defn- locale-tag-key?
  "True when `k` is an un-namespaced keyword/string matching a known language code or
  structured multi-part BCP 47 tag (`ll-Ssss`, `ll-RR`, `ll-Ssss-RR`)."
  [k]
  (when (or (and (keyword? k) (nil? (namespace k)))
            (and (string? k) (not (str/includes? k "/"))))
    (let [s (-> (if (keyword? k) (name k) k)
                str/trim
                (str/replace "_" "-")
                text/ascii-lower)]
      (or (contains? locale-aliases s)
          (contains? known-bare-locale-tags s)
          (boolean (re-matches #"[a-z]{2,3}-[a-z]{4}" s))
          (boolean (re-matches #"[a-z]{2,3}-([a-z]{2}|[0-9]{3})" s))
          (boolean (re-matches #"[a-z]{2,3}-[a-z]{4}-([a-z]{2}|[0-9]{3})" s))))))

(defn- normalize-entries-map [entries]
  (reduce-kv
   (fn [acc msg-k loc-map]
     (if (map? loc-map)
       (let [norm-locs (reduce-kv
                        (fn [m lk tmpl]
                          (assoc m (normalize-locale lk) tmpl))
                        {}
                        loc-map)]
         (update acc msg-k (fn [prev] (merge prev norm-locs))))
       acc))
   {}
   entries))

(defn- normalize-by-locale-map [by-locale]
  (reduce-kv
   (fn [acc loc-k msg-map]
     (if (map? msg-map)
       (let [norm-loc (normalize-locale loc-k)]
         (reduce-kv
          (fn [a msg-k tmpl]
            (assoc-in a [msg-k norm-loc] tmpl))
          acc
          msg-map))
       acc))
   {}
   by-locale))

(defn- locale-major-map? [m]
  (and (map? m)
       (seq m)
       (every? (fn [[k v]] (and (locale-tag-key? k) (map? v))) m)
       (let [inner-ks (mapcat keys (vals m))]
         (or (empty? inner-ks)
             (not (every? locale-tag-key? inner-ks))))))

(defn make-catalog
  "Normalize `raw` into canonical entry-major `{msg-key {norm-locale template-or-fn}}`.
  Accepts:
    - entry-major maps: `{:header/run {:en \"Run\" :zh-Hant \"執行\"}}`
    - locale-major maps: `{:en {:header/run \"Run\"} :zh-Hant {:header/run \"執行\"}}`
    - explicit wrapper maps: `{:entries {...}}` and/or `{:by-locale {...}}`"
  [raw]
  (cond
    (nil? raw)
    (with-meta {} {::catalog true})

    (true? (::catalog (meta raw)))
    raw

    (not (map? raw))
    (throw (ex-info "i18n catalog must be a map or nil" {:catalog raw}))

    (or (and (contains? raw :by-locale) (map? (:by-locale raw)))
        (and (contains? raw :entries) (map? (:entries raw))))
    (let [from-loc (if (map? (:by-locale raw))
                     (normalize-by-locale-map (:by-locale raw))
                     {})
          from-ent (if (map? (:entries raw))
                     (normalize-entries-map (:entries raw))
                     {})]
      (with-meta (merge-with merge from-loc from-ent) {::catalog true}))

    (locale-major-map? raw)
    (with-meta (normalize-by-locale-map raw) {::catalog true})

    :else
    (with-meta (normalize-entries-map raw) {::catalog true})))

(defn merge-catalogs
  "Normalize and deep-merge any number of catalogs (later catalogs override earlier
  locale entries per message key)."
  [& catalogs]
  (with-meta
    (reduce (fn [acc c]
              (if (some? c)
                (merge-with merge acc (make-catalog c))
                acc))
            {}
            catalogs)
    {::catalog true}))

(defn interpolate
  "Replace `{key}` placeholders in `template` using `params` (looked up by `(keyword key)`
  or string `key`), leaving `{unknown}` placeholders intact when absent from `params`.
  Pure character/substring scan with zero regex `$` or `\\` replacement hazards."
  [template params]
  (let [s (if (string? template) template (str (or template "")))]
    (if (or (not (map? params)) (empty? params) (not (str/includes? s "{")))
      s
      (let [n (count s)]
        (loop [idx 0
               acc (transient [])]
          (if (>= idx n)
            (apply str (persistent! acc))
            (if-some [open (str/index-of s "{" idx)]
              (if-some [close (str/index-of s "}" (inc open))]
                (let [next-open (str/index-of s "{" (inc open))]
                  (if (and (some? next-open) (< next-open close))
                    (recur (long next-open)
                           (conj! acc (subs s idx next-open)))
                    (let [acc (if (> open idx) (conj! acc (subs s idx open)) acc)
                          k-str (subs s (inc open) close)]
                      (if (empty? k-str)
                        (recur (long (inc close)) (conj! acc "{}"))
                        (let [kw (keyword k-str)
                              replacement (cond
                                            (contains? params kw) (str (get params kw))
                                            (contains? params k-str) (str (get params k-str))
                                            :else (subs s open (inc close)))]
                          (recur (long (inc close)) (conj! acc replacement)))))))
                (apply str (persistent! (conj! acc (subs s idx)))))
              (apply str (persistent! (conj! acc (subs s idx)))))))))))

(defn- missing-key-text [k]
  (str "["
       (if (keyword? k)
         (if-some [ns-p (namespace k)]
           (str ns-p "/" (name k))
           (name k))
         (str k))
       "]"))

(defn t
  "Translate message key `k` in `catalog`:
    (t catalog k)             — uses dynamic `*locale*`
    (t catalog loc k)         — uses `loc` with fallback chain to `default-locale`
    (t catalog loc k params)  — interpolates `{param}` placeholders or invokes fn entry"
  ([catalog k]
   (t catalog *locale* k nil))
  ([catalog loc k]
   (if (map? k)
     (t catalog *locale* loc k)
     (t catalog loc k nil)))
  ([catalog loc k params]
   (let [cat (make-catalog catalog)
         entry (get cat k)
         chain (fallback-chain loc default-locale)
         tmpl (when (map? entry)
                (some (fn [l] (when (contains? entry l) (get entry l))) chain))]
     (cond
       (fn? tmpl)
       (str (tmpl (or params {})))

       (some? tmpl)
       (let [s (str tmpl)]
         (if (map? params) (interpolate s params) s))

       (and (map? params) (some? (:default params)))
       (let [d (:default params)]
         (if (fn? d)
           (str (d params))
           (interpolate (str d) params)))

       :else
       (missing-key-text k)))))

(defn tr
  "Return an ergonomic view translation function `(fn ([k]) ([k params]))`:
    (tr catalog)      — reads dynamic `*locale*` on each call
    (tr catalog loc)  — bound to normalized `loc`"
  ([catalog]
   (let [cat (make-catalog catalog)]
     (fn
       ([k] (t cat *locale* k nil))
       ([k params] (t cat *locale* k params)))))
  ([catalog loc]
   (let [cat (make-catalog catalog)
         norm (normalize-locale loc)]
     (fn
       ([k] (t cat norm k nil))
       ([k params] (t cat norm k params))))))

;; ---------------------------------------------------------------------------
;; App DB helpers & store handlers

(defn locale
  "Normalized locale from `db` (`:cloview/locale`, else `:locale`, else `*locale*`)."
  [db]
  (normalize-locale (or (when (map? db) (:cloview/locale db))
                        (when (map? db) (:locale db))
                        *locale*
                        default-locale)))

(defn effective-locale
  "Resolve effective normalized locale from host `opts` and current `db`."
  [opts db]
  (normalize-locale
   (or (when (fn? (:locale-fn opts)) ((:locale-fn opts) db))
       (when (map? db) (:cloview/locale db))
       (when (map? db) (:locale db))
       (:locale opts)
       default-locale)))

(defn set-locale-in-db
  "Set normalized `loc` at `:cloview/locale` in `db` (and update `:locale` when `db`
  already contains `:locale`)."
  [db loc]
  (let [norm (normalize-locale loc)
        m (or db {})]
    (cond-> (assoc m :cloview/locale norm)
      (contains? m :locale) (assoc :locale norm))))

(defn handlers
  "Store handler map for `st/register-handlers!` registering `:cloview/set-locale` and
  subscription `:cloview/locale`. Optional `{:on-change [:my/locale-changed]}` dispatches
  `(conj on-change normalized-locale)` after updating `db`."
  ([] (handlers {}))
  ([{:keys [on-change]}]
   {:events-fx
    {:cloview/set-locale
     (fn [{:keys [db]} [_ loc]]
       (let [norm (normalize-locale loc)
             db' (set-locale-in-db db norm)]
         (cond-> {:db db'}
           (vector? on-change) (assoc :dispatch (conj on-change norm)))))}
    :subs
    {:cloview/locale (fn [db] (locale db))}}))

(defn register!
  "Register `handlers` into `cloview.core.store`."
  ([] (register! {}))
  ([opts] (st/register-handlers! (handlers opts))))

;; ---------------------------------------------------------------------------
;; Built-in framework UI catalog (composites)

(def built-in-catalog
  "Built-in translations for Cloview composite controls across `:en`, `:zh-Hant`, and
  `:zh-Hans`."
  (make-catalog
   {:chip-group/clear          {:en "Clear"               :zh-Hant "清除"               :zh-Hans "清除"}
    :month-grid/today          {:en "Today"               :zh-Hant "今天"               :zh-Hans "今天"}
    :month-grid/today-mark     {:en "(today)"             :zh-Hant "(今天)"             :zh-Hans "(今天)"}
    :month-grid/set            {:en "set"                 :zh-Hant "組"                 :zh-Hans "组"}
    :month-grid/sets           {:en "sets"                :zh-Hant "組"                 :zh-Hans "组"}
    :month-grid/min            {:en "min"                 :zh-Hant "分鐘"               :zh-Hans "分钟"}
    :month-grid/kcal           {:en "kcal"                :zh-Hant "千卡"               :zh-Hans "千卡"}
    :month-grid/done           {:en "done"                :zh-Hant "完成"               :zh-Hans "完成"}
    :task-steps/progress       {:en "{done}/{total} steps" :zh-Hant "已完成 {done}/{total} 步" :zh-Hans "已完成 {done}/{total} 步"}
    :task-steps/hide           {:en "Hide steps"          :zh-Hant "收起步驟"           :zh-Hans "收起步骤"}
    :task-steps/show           {:en "Show steps"          :zh-Hant "展開步驟"           :zh-Hans "展开步骤"}
    :approval-banner/approve   {:en "Approve"             :zh-Hant "批准"               :zh-Hans "批准"}
    :approval-banner/reject    {:en "Reject"              :zh-Hant "拒絕"               :zh-Hans "拒绝"}
    :approval-banner/required  {:en "[APPROVAL REQUIRED]" :zh-Hant "[需人工審批]"       :zh-Hans "[需人工审批]"}
    :diff-preview/empty        {:en "(no diff lines)"     :zh-Hant "(暫無差異內容)"     :zh-Hans "(暂无差异内容)"}
    :collapsible-drawer/hide   {:en "[-] Hide"            :zh-Hant "[-] 收起"           :zh-Hans "[-] 收起"}
    :collapsible-drawer/show   {:en "[+] Show"            :zh-Hant "[+] 展開"           :zh-Hans "[+] 展开"}}))

(defn ui-text
  "Look up a built-in composite UI string for `k` under `loc` (or `*locale*`)."
  ([k] (t built-in-catalog *locale* k nil))
  ([loc k] (t built-in-catalog (or loc *locale*) k nil))
  ([loc k params] (t built-in-catalog (or loc *locale*) k params)))

(defn month-grid-labels
  "Localized `:month-grid` label map for `loc` (or `*locale*`)."
  ([] (month-grid-labels *locale*))
  ([loc]
   (let [l (or loc *locale*)]
     {:prev "<"
      :next ">"
      :today (ui-text l :month-grid/today)
      :today-mark (ui-text l :month-grid/today-mark)
      :set (ui-text l :month-grid/set)
      :sets (ui-text l :month-grid/sets)
      :min (ui-text l :month-grid/min)
      :kcal (ui-text l :month-grid/kcal)
      :done (ui-text l :month-grid/done)})))
