;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.core.stream
  "Portable Data-Plane streaming registry decoupling high-frequency token, SSE, and
  subprocess log deltas from `cloview.core.store` (`app-db`).

  Design invariants:
  - Views pass an immutable `:stream-id` prop (`[:ui/stream-view {:stream-id id ...}]`),
    so `app-db` never re-renders per token chunk.
  - Monotonic `:seq` + ring-buffer trimming: `append!` assigns a strictly increasing
    `:seq` to every non-empty chunk and trims leading chunks past `:max-chunks` while
    advancing `:base-seq` (`seq == base-seq + (count chunks)`).
  - Atomic `snapshot(N) + subscribe(> N)`: `subscribe!` captures the current snapshot at
    `seq = N` and registers the listener in a single `swap-vals!` transaction, ensuring
    zero dropped and zero duplicated characters across rapid tab or step switches.
  - Burst coalescing: off-UI-thread `append!` bursts coalesce into a single UI-thread
    flush callback via `swap-vals!` on `:flush-pending?` (portable to Clojure/JVM,
    ClojureCLR, and ClojureDart).

  Pure .cljc: no reader conditionals, no host interop."
  (:require [clojure.string :as str]))

(def default-max-chunks
  "Default ring-buffer chunk retention per stream."
  4000)

(def default-executor
  "Synchronous executor: every thread is the UI thread (headless unit tests, ClojureDart)."
  {:ui-thread? (fn [] true)
   :post! (fn [f] (f))})

(defn create-registry
  "Create an isolated stream registry.
  Options:
    :executor            {:ui-thread? (fn []) :post! (fn [f])} (default: synchronous)
    :default-max-chunks  positive integer ring-buffer cap per stream (default 4000)"
  ([] (create-registry {}))
  ([{:keys [executor default-max-chunks]
     :or {default-max-chunks 4000}}]
   {::registry true
    :executor (atom (or executor default-executor))
    :default-max-chunks (max 1 (long default-max-chunks))
    :state (atom {:streams {}
                  :dirty-ids []
                  :dirty-set #{}
                  :next-sub-id 0})
    :flush-pending? (atom false)
    :draining? (atom false)}))

(defn registry?
  "True when `x` is a stream registry created by `create-registry`."
  [x]
  (and (map? x) (true? (::registry x))))

(defonce default-registry
  (create-registry))

(defn set-executor!
  "Install a host UI-thread executor `{:ui-thread? (fn []) :post! (fn [f])}` on `reg`
  (or `default-registry`). Returns `reg`."
  ([executor] (set-executor! default-registry executor))
  ([reg executor]
   (reset! (:executor reg) (or executor default-executor))
   reg))

(defn- try-acquire!
  "Portable test-and-set on boolean `flag-atom` via `swap-vals!` (avoids ClojureCLR 1.12
  boxed-boolean reference comparison in `compare-and-set!`)."
  [flag-atom]
  (let [[old _] (swap-vals! flag-atom (fn [_] true))]
    (not old)))

(defn- fresh-entry [reg max-chunks status]
  {:seq 0
   :base-seq 0
   :chunks []
   :max-chunks (max 1 (long (or max-chunks (:default-max-chunks reg) default-max-chunks)))
   :status (or status :open)
   :listeners {}})

(defn- trim-entry [entry max-c]
  (let [chunks (:chunks entry [])
        overflow (- (count chunks) max-c)]
    (if (pos? overflow)
      (assoc entry
             :chunks (subvec chunks overflow)
             :base-seq (+ (long (:base-seq entry 0)) overflow)
             :max-chunks max-c)
      (assoc entry :max-chunks max-c))))

(defn- mark-dirty [st stream-id]
  (if (contains? (:dirty-set st) stream-id)
    st
    (-> st
        (update :dirty-ids conj stream-id)
        (update :dirty-set conj stream-id))))

(defn- entry->snapshot [stream-id entry]
  (if (nil? entry)
    {:stream-id stream-id
     :seq 0
     :base-seq 0
     :chunks []
     :text ""
     :status :idle}
    (let [chunks (:chunks entry [])]
      {:stream-id stream-id
       :seq (long (:seq entry 0))
       :base-seq (long (:base-seq entry 0))
       :chunks chunks
       :text (str/join "" chunks)
       :status (:status entry :idle)})))

(defn- materialize-event [ev]
  (if (:reset? ev)
    (dissoc ev :chunks)
    (assoc ev :text (str/join "" (:chunks ev [])))))

(defn- pop-stream-deliveries! [reg]
  (let [[old _]
        (swap-vals!
         (:state reg)
         (fn [st]
           (let [ids (:dirty-ids st)]
             (if (empty? ids)
               st
               (let [sid (nth ids 0)
                     rest-ids (subvec ids 1)
                     st' (assoc st
                                :dirty-ids rest-ids
                                :dirty-set (disj (:dirty-set st) sid))]
                 (if-some [entry (get-in st' [:streams sid])]
                   (let [cleared-listeners
                         (reduce-kv (fn [m k v]
                                      (assoc m k (assoc v :events [])))
                                    {}
                                    (:listeners entry))]
                     (assoc-in st' [:streams sid :listeners] cleared-listeners))
                   st'))))))
        ids (:dirty-ids old)]
    (when (seq ids)
      (let [sid (nth ids 0)
            entry (get-in old [:streams sid])]
        {:stream-id sid
         :items (reduce-kv (fn [acc lkey {:keys [sub-id on-batch events]}]
                             (if (seq events)
                               (conj acc {:listener-key lkey
                                          :sub-id sub-id
                                          :on-batch on-batch
                                          :events events})
                               acc))
                           []
                           (:listeners entry))}))))

(defn- drain-batches! [reg]
  (loop []
    (when (try-acquire! (:draining? reg))
      (try
        (loop []
          (when-some [{:keys [stream-id items]} (pop-stream-deliveries! reg)]
            (doseq [{:keys [listener-key sub-id on-batch events]} items]
              (doseq [ev events]
                (when (= sub-id (get-in @(:state reg)
                                        [:streams stream-id :listeners listener-key :sub-id]))
                  (on-batch (materialize-event ev)))))
            (recur)))
        (finally
          (reset! (:draining? reg) false))))
    (when (pos? (count (:dirty-ids @(:state reg))))
      (recur))))

(defn- trigger-flush! [reg]
  (let [{:keys [ui-thread? post!]} @(:executor reg)]
    (if (ui-thread?)
      (when-not @(:draining? reg)
        (drain-batches! reg))
      (when (try-acquire! (:flush-pending? reg))
        (post! (fn []
                 (reset! (:flush-pending? reg) false)
                 (drain-batches! reg)))))))

(defn open!
  "Open or reconfigure `stream-id` (`:status :open`).
  Options:
    :max-chunks  positive integer ring-buffer cap for this stream
    :reset?      when true, clears existing chunks and notifies active listeners of reset"
  ([stream-id] (open! default-registry stream-id nil))
  ([reg-or-id id-or-opts]
   (if (registry? reg-or-id)
     (open! reg-or-id id-or-opts nil)
     (open! default-registry reg-or-id id-or-opts)))
  ([reg stream-id {:keys [max-chunks reset?]}]
   (let [[_ new-st]
         (swap-vals!
          (:state reg)
          (fn [st]
            (let [existing (get-in st [:streams stream-id])
                  max-c (max 1 (long (or max-chunks
                                         (:max-chunks existing)
                                         (:default-max-chunks reg)
                                         default-max-chunks)))
                  base (or existing (fresh-entry reg max-c :open))]
              (if reset?
                (let [cur-seq (long (:seq base 0))
                      new-seq (if (or (pos? cur-seq) (seq (:listeners base)))
                                (inc cur-seq)
                                0)
                      reset-ev {:stream-id stream-id
                                :reset? true
                                :seq new-seq
                                :text ""
                                :status :open}
                      listeners (:listeners base)
                      has-listeners? (boolean (seq listeners))
                      listeners' (reduce-kv (fn [m k v]
                                              (assoc m k (assoc v :events [reset-ev])))
                                            {}
                                            listeners)
                      entry' (assoc base
                                    :seq new-seq
                                    :base-seq new-seq
                                    :chunks []
                                    :max-chunks max-c
                                    :status :open
                                    :listeners listeners')]
                  (cond-> (assoc-in st [:streams stream-id] entry')
                    has-listeners? (mark-dirty stream-id)))
                (let [entry' (-> base
                                 (assoc :status :open)
                                 (trim-entry max-c))]
                  (assoc-in st [:streams stream-id] entry'))))))]
     (when (contains? (:dirty-set new-st) stream-id)
       (trigger-flush! reg))
     stream-id)))

(defn snapshot
  "Current stream snapshot `{:stream-id :seq :base-seq :chunks :text :status}`."
  ([stream-id] (snapshot default-registry stream-id))
  ([reg stream-id]
   (entry->snapshot stream-id (get-in @(:state reg) [:streams stream-id]))))

(defn append!
  "Append `chunk` to `stream-id`, returning the stream's monotonic `:seq`.
  `nil` or empty `\"\"` chunks are ignored without advancing `:seq` or queuing flushes."
  ([stream-id chunk] (append! default-registry stream-id chunk))
  ([reg stream-id chunk]
   (let [s (when (some? chunk) (str chunk))]
     (if (or (nil? s) (zero? (count s)))
       (long (get-in @(:state reg) [:streams stream-id :seq] 0))
       (let [[_ new-st]
             (swap-vals!
              (:state reg)
              (fn [st]
                (let [entry (or (get-in st [:streams stream-id])
                                (fresh-entry reg nil :open))
                      max-c (long (:max-chunks entry (:default-max-chunks reg)))
                      next-seq (inc (long (:seq entry 0)))
                      raw-chunks (conj (:chunks entry []) s)
                      overflow (- (count raw-chunks) max-c)
                      chunks' (if (pos? overflow) (subvec raw-chunks overflow) raw-chunks)
                      base-seq' (+ (long (:base-seq entry 0)) (if (pos? overflow) overflow 0))
                      cur-status (:status entry :open)
                      status' (if (= cur-status :idle) :open cur-status)
                      listeners (:listeners entry)
                      has-listeners? (boolean (seq listeners))
                      listeners'
                      (if-not has-listeners?
                        listeners
                        (reduce-kv
                         (fn [m k v]
                           (let [evs (:events v [])
                                 prev (peek evs)
                                 evs' (if (and (some? prev) (not (:reset? prev)))
                                        (conj (pop evs)
                                              (assoc prev
                                                     :to-seq next-seq
                                                     :chunks (conj (:chunks prev) s)
                                                     :status status'))
                                        (conj evs {:stream-id stream-id
                                                   :from-seq next-seq
                                                   :to-seq next-seq
                                                   :chunks [s]
                                                   :status status'}))]
                             (assoc m k (assoc v :events evs'))))
                         {}
                         listeners))
                      entry' (assoc entry
                                    :seq next-seq
                                    :base-seq base-seq'
                                    :chunks chunks'
                                    :status status'
                                    :listeners listeners')]
                  (cond-> (assoc-in st [:streams stream-id] entry')
                    has-listeners? (mark-dirty stream-id)))))]
         (when (contains? (:dirty-set new-st) stream-id)
           (trigger-flush! reg))
         (long (get-in new-st [:streams stream-id :seq])))))))

(defn unsubscribe!
  "Remove `listener-key` from `stream-id`."
  ([stream-id listener-key] (unsubscribe! default-registry stream-id listener-key))
  ([reg stream-id listener-key]
   (swap! (:state reg)
          (fn [st]
            (if (some? (get-in st [:streams stream-id]))
              (update-in st [:streams stream-id :listeners] dissoc listener-key)
              st)))
   nil))

(defn subscribe!
  "Atomically capture `(snapshot reg stream-id)` at `seq = N` and subscribe `listener-key`
  to strictly `seq > N` delta batches (`(on-batch batch)`).
  Returns `{:snapshot snap :unsubscribe! (fn [] ...)}`."
  ([stream-id listener-key on-batch]
   (subscribe! default-registry stream-id listener-key on-batch))
  ([reg stream-id listener-key on-batch]
   (let [[old-st _]
         (swap-vals!
          (:state reg)
          (fn [st]
            (let [sub-id (inc (long (:next-sub-id st 0)))
                  entry (or (get-in st [:streams stream-id])
                            (fresh-entry reg nil :idle))
                  entry' (assoc-in entry [:listeners listener-key]
                                   {:sub-id sub-id
                                    :on-batch on-batch
                                    :events []})]
              (-> st
                  (assoc :next-sub-id sub-id)
                  (assoc-in [:streams stream-id] entry')))))]
     {:snapshot (entry->snapshot stream-id (get-in old-st [:streams stream-id]))
      :unsubscribe! (fn [] (unsubscribe! reg stream-id listener-key))})))

(defn reset-stream!
  "Clear retained chunks on `stream-id`, advance `:seq` monotonically, and notify active
  listeners with `{:stream-id id :reset? true :seq new-seq :text \"\" :status status}`."
  ([stream-id] (reset-stream! default-registry stream-id))
  ([reg stream-id]
   (let [[_ new-st]
         (swap-vals!
          (:state reg)
          (fn [st]
            (let [entry (or (get-in st [:streams stream-id])
                            (fresh-entry reg nil :open))
                  new-seq (inc (long (:seq entry 0)))
                  status (:status entry :open)
                  reset-ev {:stream-id stream-id
                            :reset? true
                            :seq new-seq
                            :text ""
                            :status status}
                  listeners (:listeners entry)
                  has-listeners? (boolean (seq listeners))
                  listeners' (reduce-kv (fn [m k v]
                                          (assoc m k (assoc v :events [reset-ev])))
                                        {}
                                        listeners)
                  entry' (assoc entry
                                :seq new-seq
                                :base-seq new-seq
                                :chunks []
                                :listeners listeners')]
              (cond-> (assoc-in st [:streams stream-id] entry')
                has-listeners? (mark-dirty stream-id)))))]
     (when (contains? (:dirty-set new-st) stream-id)
       (trigger-flush! reg))
     (long (get-in new-st [:streams stream-id :seq])))))

(defn close!
  "Mark `stream-id` as `:status :closed` while keeping its snapshot buffer inspectable."
  ([stream-id] (close! default-registry stream-id))
  ([reg stream-id]
   (swap! (:state reg)
          (fn [st]
            (let [entry (or (get-in st [:streams stream-id])
                            (fresh-entry reg nil :closed))
                  listeners (reduce-kv
                             (fn [m k v]
                               (let [evs (:events v [])
                                     prev (peek evs)
                                     evs' (if (some? prev)
                                            (conj (pop evs) (assoc prev :status :closed))
                                            evs)]
                                 (assoc m k (assoc v :events evs'))))
                             {}
                             (:listeners entry))]
              (assoc-in st [:streams stream-id]
                        (assoc entry :status :closed :listeners listeners)))))
   stream-id))

(defn close-and-evict!
  "Close and completely remove `stream-id` (chunks and listeners) from `reg`."
  ([stream-id] (close-and-evict! default-registry stream-id))
  ([reg stream-id]
   (swap! (:state reg)
          (fn [st]
            (-> st
                (update :streams dissoc stream-id)
                (update :dirty-set disj stream-id))))
   stream-id))
