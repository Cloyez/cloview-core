;; SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-or-later
(ns cloview.licensing.crypto
  "Host cryptography for offline licence keys (docs/02.Reference/50.licensing.md): UTF-8, base64url,
  SHA-256, HMAC-SHA256 and ECDSA P-256 with SHA-256 (\"ES256\").

  Byte values are the host's byte arrays (JVM byte[], CLR System.Byte[], Dart
  Uint8List); the token and trial namespaces only pass them between these functions.

  Formats (identical on every host):
    public key   65 bytes, uncompressed point 0x04 || X || Y   (base64url in app config)
    private key  32 bytes, the scalar d                         (issuing tool only)
    signature    64 bytes, IEEE P1363 r || s                    (base64url in the token)

  ES256 because both desktop runtimes verify it without extra packages: JDK 11+ (SunEC;
  a jlink image up to JDK 21 must include the jdk.crypto.ec module) and .NET (ECDsa on
  every OS). Ed25519 would need JDK 15+ and a NuGet package on .NET. On ClojureDart,
  SHA-256/HMAC use package:crypto and ES256 uses package:pointycastle."
  (:require [clojure.string :as str]
            #?@(:cljd [["dart:convert" :as dc]
                       ["dart:math" :as math]
                       ["dart:typed_data" :as td]
                       ["package:crypto/crypto.dart" :as crypto]
                       ["package:pointycastle/export.dart" :as pc]])))

;; ---------------------------------------------------------------------------
;; ClojureDart

#?(:cljd
   (do
     (defn utf8 ^td/Uint8List [s]
       (td/Uint8List.fromList (.encode dc/utf8 (str s))))

     (defn utf8-str ^String [^td/Uint8List b]
       (.decode dc/utf8 b))

     (defn b64url-encode ^String [^td/Uint8List b]
       (str/replace (.encode dc/base64Url b) #"=+$" ""))

     (defn b64url-decode
       "Bytes of a base64url string (padding optional), or nil when malformed."
       [s]
       (when (and (string? s) (re-matches #"[A-Za-z0-9_-]*=*" s))
         (let [t (str/replace s #"=+$" "")
               rem4 (mod (count t) 4)]
           (when (not= 1 rem4)
             (let [padded (str t (subs "==" 0 (mod (- 4 rem4) 4)))]
               (try (.decode dc/base64Url padded)
                    (catch Object _ nil)))))))

     (defn sha256 ^td/Uint8List [^td/Uint8List b]
       (let [^crypto/Digest d (.convert crypto/sha256 b)]
         (td/Uint8List.fromList (.-bytes d))))

     (defn hmac-sha256 ^td/Uint8List [^td/Uint8List k ^td/Uint8List b]
       (let [hm (crypto/Hmac crypto/sha256 k)
             ^crypto/Digest d (.convert hm b)]
         (td/Uint8List.fromList (.-bytes d))))

     (defn hex ^String [^td/Uint8List b]
       (let [digits "0123456789abcdef"
             n (.-length b)
             sb (StringBuffer)]
         (dotimes [i n]
           (let [v (bit-and (aget b i) 0xff)
                 hi (bit-shift-right v 4)
                 lo (bit-and v 0x0f)]
             (.writeCharCode sb (.codeUnitAt digits hi))
             (.writeCharCode sb (.codeUnitAt digits lo))))
         (.toString sb)))

     (defn byte-count [^td/Uint8List b]
       (.-length b))

     (def ^:private p256-delay (delay (pc/ECCurve_secp256r1)))

     (defn- p256 ^pc/ECDomainParameters [] @p256-delay)

     (defn- bytes->bigint ^BigInt [^td/Uint8List b]
       (if (zero? (.-length b))
         BigInt/zero
         (BigInt/parse (hex b) .radix 16)))

     (defn- bigint->bytes32 ^td/Uint8List [^BigInt n]
       (let [s (.padLeft (.toRadixString n 16) 64 "0")
             s (if (> (.-length s) 64) (.substring s (- (.-length s) 64)) s)
             out (td/Uint8List 32)]
         (dotimes [i 32]
           (let [idx (* i 2)]
             (aset out i (int/parse (.substring s idx (+ idx 2)) .radix 16))))
         out))

     (defn- secure-random ^pc/SecureRandom []
       (let [rng (math/Random.secure)
             seed (td/Uint8List 32)]
         (dotimes [i 32]
           (aset seed i (.nextInt rng 256)))
         (doto (pc/FortunaRandom)
           (.seed (pc/KeyParameter seed)))))

     (defn- public-key [pub]
       (when (instance? td/Uint8List pub)
         (let [^td/Uint8List pub pub]
           (when (and (= 65 (.-length pub)) (= 4 (aget pub 0)))
             (let [domain (p256)
                   ^pc/ECCurve curve (.-curve domain)
                   pt (.decodePoint curve pub)]
               ;; pointycastle's uncompressed decodePoint checks x < q and y < q, not the
               ;; curve equation y^2 = x^3 + a*x + b (cofactor h = 1 on P-256)
               (when (and (some? pt) (not (.-isInfinity ^pc/ECPoint pt)))
                 (let [^pc/ECPoint pt pt
                       fx (.-x pt)
                       fy (.-y pt)
                       fa (.-a curve)
                       fb (.-b curve)]
                   (when (and (some? fx) (some? fy) (some? fa) (some? fb))
                     (let [^pc/ECFieldElement fx fx
                           ^pc/ECFieldElement fy fy
                           ^pc/ECFieldElement fa fa
                           ^pc/ECFieldElement fb fb
                           ^pc/ECFieldElement x2 (.square fx)
                           ^pc/ECFieldElement x2a (. x2 "+" fa)
                           ^pc/ECFieldElement x3ax (. x2a "*" fx)
                           ^pc/ECFieldElement rhs (. x3ax "+" fb)
                           ^pc/ECFieldElement lhs (.square fy)]
                       (when (= (.toBigInteger lhs) (.toBigInteger rhs))
                         (pc/ECPublicKey pt domain)))))))))))

     (defn es256-verify
       "True when `sig` (64-byte r || s) is a valid ES256 signature of `msg` by `pub`."
       [pub msg sig]
       (try
         (if (and (instance? td/Uint8List msg)
                  (instance? td/Uint8List sig)
                  (= 64 (.-length ^td/Uint8List sig)))
           (if-some [^pc/ECPublicKey k (public-key pub)]
             (let [^td/Uint8List msg msg
                   ^td/Uint8List sig sig
                   r (bytes->bigint (.sublist sig 0 32))
                   s (bytes->bigint (.sublist sig 32 64))
                   signer (doto (pc/ECDSASigner (pc/SHA256Digest))
                            (.init false (pc/PublicKeyParameter k)))]
               (.verifySignature signer msg (pc/ECSignature r s)))
             false)
           false)
         (catch Object _ false)))

     (defn es256-keypair
       "{:public 65 bytes :private 32 bytes} — for the issuing tool and tests."
       []
       (let [domain (p256)
             params (pc/ParametersWithRandom (pc/ECKeyGeneratorParameters domain) (secure-random))
             gen (doto (pc/ECKeyGenerator)
                   (.init params))
             pair (.generateKeyPair gen)
             ^pc/ECPublicKey pub (.-publicKey pair)
             ^pc/ECPrivateKey priv (.-privateKey pair)
             ^pc/ECPoint q (.-Q pub)
             ^BigInt d (.-d priv)]
         {:public (.getEncoded q false)
          :private (bigint->bytes32 d)}))

     (defn es256-sign
       "64-byte r || s signature of `msg` with keypair {:private 32 bytes} (the map
       es256-keypair returns; .NET also needs :public)."
       ^td/Uint8List [{:keys [private]} ^td/Uint8List msg]
       (let [priv (pc/ECPrivateKey (bytes->bigint ^td/Uint8List private) (p256))
             params (pc/ParametersWithRandom (pc/PrivateKeyParameter priv) (secure-random))
             signer (doto (pc/ECDSASigner (pc/SHA256Digest))
                      (.init true params))
             ^pc/ECSignature sig (.generateSignature signer msg)
             out (td/Uint8List 64)]
         (.setRange out 0 32 (bigint->bytes32 (.-r sig)))
         (.setRange out 32 64 (bigint->bytes32 (.-s sig)))
         out))))

;; ---------------------------------------------------------------------------
;; Clojure/JVM

#?(:cljd nil
   :clj
   (do
     (defn utf8 ^bytes [^String s] (.getBytes s java.nio.charset.StandardCharsets/UTF_8))
     (defn utf8-str [^bytes b] (String. b java.nio.charset.StandardCharsets/UTF_8))
     (defn b64url-encode [^bytes b] (.encodeToString (.withoutPadding (java.util.Base64/getUrlEncoder)) b))
     (defn b64url-decode
       "Bytes of a base64url string (padding optional), or nil when malformed."
       [s]
       (when (string? s)
         (try (.decode (java.util.Base64/getUrlDecoder) ^String s)
              (catch IllegalArgumentException _ nil))))
     (defn sha256 ^bytes [^bytes b] (.digest (java.security.MessageDigest/getInstance "SHA-256") b))
     (defn hmac-sha256 ^bytes [^bytes k ^bytes b]
       (let [m (javax.crypto.Mac/getInstance "HmacSHA256")]
         (.init m (javax.crypto.spec.SecretKeySpec. k "HmacSHA256"))
         (.doFinal m b)))
     (defn hex [^bytes b] (apply str (map #(format "%02x" (bit-and (long %) 0xff)) b)))
     (defn byte-count [^bytes b] (alength b))

     (def ^:private p256
       (delay (let [ps (java.security.AlgorithmParameters/getInstance "EC")]
                (.init ps (java.security.spec.ECGenParameterSpec. "secp256r1"))
                (.getParameterSpec ps java.security.spec.ECParameterSpec))))

     (defn- unsigned-bytes ^bytes [^bytes b from to] (java.util.Arrays/copyOfRange b (int from) (int to)))

     (defn- der-int
       "DER INTEGER of the unsigned big-endian bytes `b`."
       [^bytes b]
       (let [v (drop-while zero? (seq b))
             v (if (empty? v) [0] v)
             v (if (neg? (first v)) (cons 0 v) v)]   ; high bit set: prepend 0x00
         (concat [2 (count v)] v)))

     (defn- p1363->der ^bytes [^bytes sig]
       (let [body (concat (der-int (unsigned-bytes sig 0 32)) (der-int (unsigned-bytes sig 32 64)))]
         (byte-array (map unchecked-byte (concat [0x30 (count body)] body)))))

     (defn- der->p1363 ^bytes [^bytes der]
       (let [v (vec der)
             rlen (nth v 3)
             r (subvec v 4 (+ 4 rlen))
             slen (nth v (+ 5 rlen))
             s (subvec v (+ 6 rlen) (+ 6 rlen slen))
             pad32 (fn [x] (let [x (drop-while zero? x)] (concat (repeat (- 32 (count x)) 0) x)))]
         (byte-array (map unchecked-byte (concat (pad32 r) (pad32 s))))))

     (defn- public-key [^bytes pub]
       (when (and (= 65 (alength pub)) (= 4 (aget pub 0)))
         (let [x (BigInteger. 1 (unsigned-bytes pub 1 33))
               y (BigInteger. 1 (unsigned-bytes pub 33 65))]
           (.generatePublic (java.security.KeyFactory/getInstance "EC")
                            (java.security.spec.ECPublicKeySpec. (java.security.spec.ECPoint. x y) @p256)))))

     (defn es256-verify
       "True when `sig` (64-byte r || s) is a valid ES256 signature of `msg` by `pub`."
       [^bytes pub ^bytes msg ^bytes sig]
       (try
         (if-some [k (public-key pub)]
           (and (= 64 (alength sig))
                (let [v (java.security.Signature/getInstance "SHA256withECDSA")]
                  (.initVerify v ^java.security.PublicKey k)
                  (.update v msg)
                  (.verify v (p1363->der sig))))
           false)
         (catch java.security.GeneralSecurityException _ false)))

     (defn- fixed32 ^bytes [^BigInteger n]
       (let [b (.toByteArray n)
             b (if (> (alength b) 32) (unsigned-bytes b (- (alength b) 32) (alength b)) b)]
         (byte-array (map unchecked-byte (concat (repeat (- 32 (alength b)) 0) (seq b))))))

     (defn es256-keypair
       "{:public 65 bytes :private 32 bytes} — for the issuing tool and tests."
       []
       (let [g (java.security.KeyPairGenerator/getInstance "EC")
             _ (.initialize g (java.security.spec.ECGenParameterSpec. "secp256r1"))
             kp (.generateKeyPair g)
             ^java.security.interfaces.ECPublicKey pub (.getPublic kp)
             ^java.security.interfaces.ECPrivateKey priv (.getPrivate kp)
             w (.getW pub)]
         {:public (byte-array (map unchecked-byte (concat [4] (fixed32 (.getAffineX w)) (fixed32 (.getAffineY w)))))
          :private (fixed32 (.getS priv))}))

     (defn es256-sign
       "64-byte r || s signature of `msg` with keypair {:private 32 bytes} (the map
       es256-keypair returns; .NET also needs :public)."
       ^bytes [{:keys [^bytes private]} ^bytes msg]
       (let [k (.generatePrivate (java.security.KeyFactory/getInstance "EC")
                                 (java.security.spec.ECPrivateKeySpec. (BigInteger. 1 private) @p256))
             s (java.security.Signature/getInstance "SHA256withECDSA")]
         (.initSign s ^java.security.PrivateKey k)
         (.update s msg)
         (der->p1363 (.sign s))))))

;; ---------------------------------------------------------------------------
;; ClojureCLR

#?(:cljr
   (do
     (defn utf8 [s] (.GetBytes System.Text.Encoding/UTF8 ^String s))
     (defn utf8-str [b] (.GetString System.Text.Encoding/UTF8 b))
     (defn b64url-encode [b]
       (-> (System.Convert/ToBase64String b) (str/replace "+" "-") (str/replace "/" "_") (str/replace "=" "")))
     (defn b64url-decode
       "Bytes of a base64url string (padding optional), or nil when malformed."
       [s]
       (when (and (string? s) (re-matches #"[A-Za-z0-9_-]*=*" s))
         (let [t (-> (str/replace s #"=+$" "") (str/replace "-" "+") (str/replace "_" "/"))
               t (str t (subs "===" 0 (mod (- 4 (mod (count t) 4)) 4)))]
           (try (System.Convert/FromBase64String t)
                (catch System.FormatException _ nil)))))
     (defn sha256 [b] (.ComputeHash (System.Security.Cryptography.SHA256/Create) b))
     (defn hmac-sha256 [k b] (.ComputeHash (System.Security.Cryptography.HMACSHA256. k) b))
     (defn hex [b] (.ToLowerInvariant (System.Convert/ToHexString b)))
     (defn byte-count [b] (.Length b))

     (defn- slice [b from n]
       (let [out (make-array System.Byte n)]
         (System.Array/Copy b (int from) out 0 (int n))
         out))

     (defn- p256-key
       "ECDsa for a 65-byte public point (and optionally a 32-byte private scalar)."
       [pub priv]
       ;; ECParameters and ECPoint are structs: fields are written on boxed copies by
       ;; reflection, which keeps the writes (verified on ClojureCLR 1.12.6)
       (let [p (System.Security.Cryptography.ECParameters.)
             pt (System.Security.Cryptography.ECPoint.)]
         (set! (.-X pt) (slice pub 1 32))
         (set! (.-Y pt) (slice pub 33 32))
         (set! (.-Curve p) System.Security.Cryptography.ECCurve+NamedCurves/nistP256)
         (set! (.-Q p) pt)
         (when priv (set! (.-D p) priv))
         (System.Security.Cryptography.ECDsa/Create p)))

     (defn es256-verify
       "True when `sig` (64-byte r || s) is a valid ES256 signature of `msg` by `pub`."
       [pub msg sig]
       (try
         (and (= 65 (.Length pub)) (= 4 (aget pub 0)) (= 64 (.Length sig))
              (.VerifyData (p256-key pub nil) msg sig System.Security.Cryptography.HashAlgorithmName/SHA256))
         (catch System.Exception _ false)))

     (defn es256-keypair
       "{:public 65 bytes :private 32 bytes} — for the issuing tool and tests."
       []
       (let [ec (System.Security.Cryptography.ECDsa/Create System.Security.Cryptography.ECCurve+NamedCurves/nistP256)
             ps (.ExportParameters ec true)
             q (.-Q ps)
             pub (make-array System.Byte 65)]
         (aset pub 0 (byte 4))
         (System.Array/Copy (.-X q) 0 pub 1 32)
         (System.Array/Copy (.-Y q) 0 pub 33 32)
         {:public pub :private (.-D ps)}))

     (defn es256-sign
       "64-byte r || s signature of `msg` with keypair {:public 65 bytes :private 32 bytes}."
       [{:keys [public private]} msg]
       (.SignData (p256-key public private) msg System.Security.Cryptography.HashAlgorithmName/SHA256))))
