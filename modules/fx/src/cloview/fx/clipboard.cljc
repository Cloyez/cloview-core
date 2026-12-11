;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.fx.clipboard
  "Cross-host system clipboard effects and coeffect.

  Effects
    :clipboard/copy  \"text\"
                     or {:text \"text\" :on-success [:copied] :on-failure [:copy-failed]}
                     or a sequential collection of such strings/maps.
    :clipboard/read  {:on-success [:got-clipboard] :on-failure [:read-failed]}

  Coeffect
    :clipboard       current clipboard string (or last copied string in headless tests)

  Host app modules (`cloview.javafx.app`, `cloview.wpf.app`) call `(install!)` and wire
  their native UI-thread clipboard backend via `(set-backend! {:copy! ... :read! ...})`."
  (:require [cloview.core.store :as st]))

(defonce ^:private last-copied (atom nil))
(defonce ^:private host-backend (atom nil))

(defn set-backend!
  "Configure host clipboard callbacks `{:copy! (fn [s] ...) :read! (fn [] ...)}`."
  [backend-map]
  (reset! host-backend backend-map))

(defn last-copied-text
  "Last string copied through `copy-text!` or the `:clipboard/copy` effect."
  []
  @last-copied)

(defn reset-memory-clipboard!
  "Clear the in-memory `last-copied` fallback value (for deterministic unit tests)."
  []
  (reset! last-copied nil)
  nil)

(defn copy-text!
  "Copy `text` (coerced to string, nil -> \"\") to the in-memory record and active host
  OS clipboard backend. Returns the copied string."
  [text]
  (let [s (str (or text ""))]
    (reset! last-copied s)
    (if-some [copy-fn (:copy! @host-backend)]
      (copy-fn s)
      #?(:cljd nil
         :clj (when-not (java.awt.GraphicsEnvironment/isHeadless)
                (try
                  (let [sel (java.awt.datatransfer.StringSelection. ^String s)
                        cb (.getSystemClipboard (java.awt.Toolkit/getDefaultToolkit))]
                    (.setContents ^java.awt.datatransfer.Clipboard cb sel nil))
                  (catch Throwable _ nil)))
         :cljr nil))
    s))

(defn read-text
  "Read current clipboard text from the host backend when available, falling back to
  `last-copied-text`."
  []
  (let [host-val (when-some [read-fn (:read! @host-backend)]
                   (read-fn))]
    (if (some? host-val)
      (str host-val)
      @last-copied)))

(defn- run-copy-one! [spec dispatch!]
  (let [{:keys [text on-success on-failure]} (if (map? spec) spec {:text spec})]
    (try
      (let [copied (copy-text! text)]
        (when (vector? on-success)
          (dispatch! (conj on-success copied))))
      (catch #?(:cljd dynamic :clj Throwable :cljr System.Exception) ex
        (when (vector? on-failure)
          (dispatch! (conj on-failure {:error (or (ex-message ex) (str ex))})))))))

(defn- copy-fx! [value {:keys [dispatch!]}]
  (cond
    (nil? value) nil
    (or (string? value) (map? value)) (run-copy-one! value dispatch!)
    (sequential? value) (doseq [item value :when (some? item)]
                          (run-copy-one! item dispatch!))
    :else (run-copy-one! {:text (str value)} dispatch!)))

(defn- run-read-one! [{:keys [on-success on-failure]} dispatch!]
  (try
    (let [txt (or (read-text) "")]
      (when (vector? on-success)
        (dispatch! (conj on-success (str txt)))))
    (catch #?(:cljd dynamic :clj Throwable :cljr System.Exception) ex
      (when (vector? on-failure)
        (dispatch! (conj on-failure {:error (or (ex-message ex) (str ex))}))))))

(defn- read-fx! [value {:keys [dispatch!]}]
  (cond
    (nil? value) nil
    (map? value) (run-read-one! value dispatch!)
    (sequential? value) (doseq [item value :when (map? item)]
                          (run-read-one! item dispatch!))
    :else nil))

(defn install!
  "Register `:clipboard/copy`, `:clipboard/read`, and coeffect `:clipboard`."
  []
  (st/reg-fx :clipboard/copy copy-fx!)
  (st/reg-fx :clipboard/read read-fx!)
  (st/reg-cofx :clipboard (fn [cofx] (assoc cofx :clipboard (read-text))))
  :installed)
