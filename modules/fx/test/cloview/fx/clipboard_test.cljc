;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.fx.clipboard-test
  (:require [clojure.test :refer [deftest is testing]]
            [cloview.core.store :as st]
            [cloview.fx.clipboard :as clipboard]))

(deftest clipboard-copy-read-and-coeffect
  (let [host-buf (atom nil)]
    (try
      (clipboard/reset-memory-clipboard!)
      (clipboard/set-backend!
       {:copy! (fn [s] (reset! host-buf s))
        :read! (fn [] @host-buf)})
      (clipboard/install!)
      (st/register-handlers!
       {:events-fx
        {:clip-test/copy-str
         (fn [_ [_ s]]
           {:clipboard/copy s})
         :clip-test/copy-map
         (fn [_ [_ s]]
           {:clipboard/copy {:text s
                             :on-success [:clip-test/copied]
                             :on-failure [:clip-test/failed]}})
         :clip-test/copy-batch
         (fn [_ [_ items]]
           {:clipboard/copy items})
         :clip-test/read
         (fn [_ _]
           {:clipboard/read {:on-success [:clip-test/read-ok]
                             :on-failure [:clip-test/failed]}})
         :clip-test/paste-from-cofx
         {:interceptors [(st/inject-cofx :clipboard)]
          :handler (fn [{:keys [db clipboard]} _]
                     {:db (assoc db :pasted clipboard)})}}
        :events-db
        {:clip-test/copied (fn [db [_ s]] (update db :copied (fnil conj []) s))
         :clip-test/read-ok (fn [db [_ s]] (assoc db :read-val s))
         :clip-test/failed (fn [db [_ err]] (update db :errors (fnil conj []) err))}})

      (testing ":clipboard/copy with plain string and map {:text :on-success}"
        (let [store (st/create-store {:db {}})]
          (is (nil? (clipboard/last-copied-text)))
          (st/dispatch! store [:clip-test/copy-str "acm.org"])
          (is (= "acm.org" (clipboard/last-copied-text)))
          (is (= "acm.org" @host-buf))
          (st/dispatch! store [:clip-test/copy-map "ieee.org"])
          (is (= "ieee.org" (clipboard/last-copied-text)))
          (is (= ["ieee.org"] (:copied (st/db store))))

          (testing ":clipboard/read and :clipboard coeffect"
            (reset! host-buf "external.example.org")
            (st/dispatch! store [:clip-test/read])
            (is (= "external.example.org" (:read-val (st/db store))))
            (st/dispatch! store [:clip-test/paste-from-cofx])
            (is (= "external.example.org" (:pasted (st/db store)))))

          (testing "sequential batch :clipboard/copy and fallback when host read returns nil"
            (st/dispatch! store [:clip-test/copy-batch
                                 ["first.io"
                                  {:text "second.io" :on-success [:clip-test/copied]}]])
            (is (= "second.io" (clipboard/last-copied-text)))
            (is (= ["ieee.org" "second.io"] (:copied (st/db store))))
            (reset! host-buf nil)
            (is (= "second.io" (clipboard/read-text))
                "falls back to last-copied-text when host backend returns nil"))))

      (testing ":on-failure dispatch when custom host backend throws"
        (clipboard/set-backend!
         {:copy! (fn [_] (throw (ex-info "clipboard locked" {})))
          :read! (fn [] (throw (ex-info "read denied" {})))})
        (let [store (st/create-store {:db {:errors []}})]
          (st/dispatch! store [:clip-test/copy-map "fail.org"])
          (st/dispatch! store [:clip-test/read])
          (is (= 2 (count (:errors (st/db store)))))
          (is (= "clipboard locked" (get-in (st/db store) [:errors 0 :error])))
          (is (= "read denied" (get-in (st/db store) [:errors 1 :error])))))
      (finally
        (clipboard/set-backend! nil)
        (clipboard/reset-memory-clipboard!)))))
