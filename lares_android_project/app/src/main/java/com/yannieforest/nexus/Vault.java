/*
   LARES  |  Copyright (c) 2026 Yannie D. Forest. All rights reserved.
   NO LICENCE IS GRANTED. No copying, adaptation, redistribution, reverse
   engineering or commercial use without the author's written permission.
   See LICENCE.txt.
*/
package com.yannieforest.nexus;

import android.annotation.TargetApi;
import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.CancellationSignal;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyInfo;
import android.security.keystore.KeyPermanentlyInvalidatedException;
import android.security.keystore.KeyProperties;
import android.security.keystore.UserNotAuthenticatedException;
import android.util.Base64;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.security.Key;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.UnrecoverableKeyException;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONException;
import org.json.JSONObject;

/* The device's own protected store, for the two things Lares asks of it (from 0.15): to seal a few bytes, and to open
   them again on this device alone. It is Android's Keystore. For each sealing the Keystore makes a key of its own (AES,
   256 bits), which it never gives out: where the device has the hardware for it, the key lives there, and this class
   says whether it does (look). What was sealed goes back to the page, which keeps it with the person's record.

   A key may be made to ask first: the Keystore then uses it only for a few seconds after the device has seen the
   person's fingerprint or been given the code of its lock screen. The question is the device's own, never Lares'. If
   that code is taken away altogether, Android gives such a key up for good.

   Kept to what every Android from 7 on has, for Fire tablets are often older than telephones. */
final class Vault {
    /* a reason the page can put into words */
    static final class Why extends Exception {
        final String code;

        Why(String code) {
            super(code);
            this.code = code;
        }
    }

    interface Answer {
        void give(JSONObject o);
    }

    private interface Work {
        JSONObject go() throws Exception;
    }

    private static final String TAG = "LaresVault";
    private static final String STORE = "AndroidKeyStore";
    private static final String NAME = "lares-store-";
    private static final byte[] MARK = "lares-store 1".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    /* how long an answered question serves: enough to seal and to try once, and no more */
    private static final int SECONDS = 15;
    static final int ASKED = 0x4c41;

    private final Activity at;
    private final ExecutorService one = Executors.newSingleThreadExecutor();
    private Boolean on;
    private Boolean hard;
    private Runnable yes;
    private Answer waits;

    Vault(Activity at) {
        this.at = at;
    }

    /* asked on the screen's own thread; the Keystore works on another, one thing at a time */
    void ask(final String op, final JSONObject arg, final Answer answer) {
        switch (op) {
            case "look":
                work(answer, () -> {
                    tryOnce();
                    return new JSONObject().put("on", on).put("kind", "keystore").put("hard", hard == null ? JSONObject.NULL : hard)
                            .put("by", by()).put("what", at.getResources().getConfiguration().smallestScreenWidthDp >= 600 ? "tablet" : "phone");
                });
                return;
            case "seal": {
                final boolean ask = arg.optBoolean("ask");
                final Work seal = () -> new JSONObject().put("b", text(seal(bytes(arg, "d", 4096), ask))).put("by", ask ? by() : "quiet");
                if (ask) question("Seal your space with this device", "unset", answer, () -> work(answer, seal));
                else work(answer, seal);
                return;
            }
            case "open": {
                final Work open = () -> new JSONObject().put("d", text(open(bytes(arg, "b", 16384))));
                byte[] b;
                try {
                    b = bytes(arg, "b", 16384);
                } catch (Why e) {
                    answer.give(say("odd"));
                    return;
                }
                if (b[1] == 0) work(answer, open);
                // the trial that follows a sealing at once: the question just answered still serves
                else if ("add".equals(arg.optString("say"))) raw(o -> {
                    if ("ask".equals(o.optString("why"))) question("Seal your space with this device", "changed", answer, () -> work(answer, open));
                    else answer.give(o);
                }, open);
                else question("Open your space", "changed", answer, () -> work(answer, open));
                return;
            }
            case "forget":
                work(answer, () -> {
                    KeyStore s = store();
                    String name = name(bytes(arg, "b", 16384));
                    if (s.containsAlias(name)) s.deleteEntry(name);
                    return new JSONObject();
                });
                return;
            default:
                answer.give(say("odd"));
        }
    }

    /* a key that still asks after its question was answered did not take the answer: that is a no */
    private void work(final Answer answer, final Work w) {
        raw(o -> answer.give("ask".equals(o.optString("why")) ? say("no") : o), w);
    }

    private void raw(final Answer answer, final Work w) {
        one.execute(() -> {
            JSONObject o;
            try {
                o = w.go();
            } catch (Exception e) {
                o = say(why(e));
                Log.w(TAG, "refused: " + e.getClass().getSimpleName());
            }
            final JSONObject done = o;
            at.runOnUiThread(() -> answer.give(done));
        });
    }

    private static String why(Exception e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof Why) return ((Why) t).code;
            if (t instanceof UserNotAuthenticatedException) return "ask";
            if (t instanceof KeyPermanentlyInvalidatedException || t instanceof UnrecoverableKeyException) return "changed";
        }
        return "odd";
    }

    static JSONObject say(String why) {
        try {
            return new JSONObject().put("why", why);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    private static byte[] bytes(JSONObject arg, String name, int most) throws Why {
        byte[] b;
        try {
            b = Base64.decode(arg.optString(name), Base64.DEFAULT);
        } catch (IllegalArgumentException e) {
            throw new Why("odd");
        }
        if (b.length < 2 || b.length > most) throw new Why("odd");
        return b;
    }

    private static String text(byte[] b) {
        return Base64.encodeToString(b, Base64.NO_WRAP);
    }

    private static KeyStore store() throws Exception {
        KeyStore s = KeyStore.getInstance(STORE);
        s.load(null);
        return s;
    }

    /* version (1), whether it asks (1), the key's own number (16), the length of the starting value (1), that value, the
       sealed bytes */
    private static byte[] seal(byte[] d, boolean ask) throws Exception {
        byte[] n = new byte[16];
        new SecureRandom().nextBytes(n);
        KeyGenParameterSpec.Builder b = new KeyGenParameterSpec.Builder(name(n, 0), KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE);
        if (ask) {
            b.setUserAuthenticationRequired(true);
            if (Build.VERSION.SDK_INT >= 30) b.setUserAuthenticationParameters(SECONDS, KeyProperties.AUTH_BIOMETRIC_STRONG | KeyProperties.AUTH_DEVICE_CREDENTIAL);
            else b.setUserAuthenticationValidityDurationSeconds(SECONDS);
        }
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE);
        g.init(b.build());
        SecretKey k = g.generateKey();
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, k);
            c.updateAAD(MARK);
            c.updateAAD(new byte[] {(byte) (ask ? 1 : 0)});
            byte[] ct = c.doFinal(d), iv = c.getIV();
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            o.write(1);
            o.write(ask ? 1 : 0);
            o.write(n);
            o.write(iv.length);
            o.write(iv);
            o.write(ct);
            return o.toByteArray();
        } catch (Exception e) {
            store().deleteEntry(name(n, 0));
            throw e;
        }
    }

    private static byte[] open(byte[] b) throws Exception {
        String name = name(b);
        int n = b[18] & 255;
        if (n < 12 || n > 16 || b.length < 19 + n + 16) throw new Why("odd");
        Key k = store().getKey(name, null);
        if (k == null) throw new Why("changed");
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, k, new GCMParameterSpec(128, Arrays.copyOfRange(b, 19, 19 + n)));
        c.updateAAD(MARK);
        c.updateAAD(new byte[] {b[1]});
        return c.doFinal(b, 19 + n, b.length - 19 - n);
    }

    private static String name(byte[] b) throws Why {
        if (b.length < 19 || b[0] != 1 || (b[1] != 0 && b[1] != 1)) throw new Why("odd");
        return name(b, 2);
    }

    private static String name(byte[] n, int from) {
        StringBuilder s = new StringBuilder(NAME);
        for (int i = from; i < from + 16; i++) s.append(String.format("%02x", n[i] & 255));
        return s.toString();
    }

    /* whether the Keystore does what Lares asks, tried once, and whether its keys live in the hardware */
    private void tryOnce() {
        if (on != null) return;
        try {
            byte[] d = new byte[32];
            new SecureRandom().nextBytes(d);
            byte[] b = seal(d, false);
            KeyStore s = store();
            try {
                on = Arrays.equals(d, open(b));
                SecretKey k = (SecretKey) s.getKey(name(b), null);
                KeyInfo i = (KeyInfo) SecretKeyFactory.getInstance(k.getAlgorithm(), STORE).getKeySpec(k, KeyInfo.class);
                hard = Build.VERSION.SDK_INT >= 31 ? Newer.hard(i) : i.isInsideSecureHardware();
            } finally {
                s.deleteEntry(name(b));
            }
        } catch (Exception e) {
            Log.w(TAG, "the Keystore could not be tried: " + e);
            if (on == null) on = false;
        }
    }

    /* ---------- the device's own question ---------- */

    private KeyguardManager guard() {
        return (KeyguardManager) at.getSystemService(Context.KEYGUARD_SERVICE);
    }

    /* how the device can ask: a fingerprint, its code, not at all ("quiet": some tablets have a code and no way for an
       app to ask for it), or not yet, for it has no code ("unset") */
    private String by() {
        KeyguardManager g = guard();
        if (g == null || !g.isDeviceSecure()) return "unset";
        if (Build.VERSION.SDK_INT >= 30) {
            if (Newer.can(at, BiometricManager.Authenticators.BIOMETRIC_STRONG)) return "finger";
            if (Newer.can(at, Newer.EITHER)) return "code";
        }
        return older() != null ? "code" : "quiet";
    }

    /* the lock screen's own question, as Android asked it before it had one for apps */
    @SuppressWarnings("deprecation")
    private Intent older() {
        KeyguardManager g = guard();
        Intent i = g == null ? null : g.createConfirmDeviceCredentialIntent("Lares", question);
        return i != null && i.resolveActivity(at.getPackageManager()) != null ? i : null;
    }

    private String question = "Open your space";

    /* none: what is said where the device has no code. A sealing waits for one to be set; what was sealed under a code that
       has been taken away since is lost, for Android gave its key up with the code */
    private void question(String say, String none, Answer answer, Runnable then) {
        if (waits != null) {
            answer.give(say("cancel"));
            return;
        }
        question = say;
        if (by().equals("unset")) {
            answer.give(say(none));
            return;
        }
        waits = answer;
        yes = then;
        Log.i(TAG, "asks");
        if (Build.VERSION.SDK_INT >= 30 && Newer.can(at, Newer.EITHER)) {
            Newer.ask(at, say, this::answered);
            return;
        }
        Intent i = older();
        if (i == null) answered("");
        else at.startActivityForResult(i, ASKED);
    }

    /* the question answered: "" for yes, else the reason */
    void answered(String why) {
        Answer a = waits;
        Runnable y = yes;
        waits = null;
        yes = null;
        if (a == null) return;
        if (why.isEmpty()) y.run();
        else a.give(say(why));
    }

    /* For the builds alone, on Androids whose web view is too old to show the page: the store by itself. A sealing that
       does not ask, opened, changed, forgotten; then, where the device can ask, one that does. */
    void selfTest(final Answer said) {
        final JSONObject r = new JSONObject();
        final String d = text(new byte[] {1, 2, 3, 4, 5, 6, 7, 8});
        ask("look", new JSONObject(), look -> {
            put(r, "look", look);
            put(r, "android", Build.VERSION.SDK_INT);
            step(r, d, false, () -> {
                if (!"code".equals(look.optString("by")) && !"finger".equals(look.optString("by"))) said.give(r);
                else step(r, d, true, () -> said.give(r));
            });
        });
    }

    private void step(final JSONObject r, final String d, final boolean asks, final Runnable then) {
        final String s = asks ? "asked " : "quiet ";
        ask("seal", put(put(new JSONObject(), "d", d), "ask", asks), sealed -> {
            final String b = sealed.optString("b");
            if (b.isEmpty()) {
                put(r, s + "sealed", sealed.optString("why"));
                then.run();
                return;
            }
            final byte[] raw = Base64.decode(b, Base64.DEFAULT);
            raw[raw.length - 1] ^= 1;
            ask("open", put(put(new JSONObject(), "b", b), "say", "add"), one -> {
                put(r, s + "opened", d.equals(one.optString("d")));
                ask("open", put(put(new JSONObject(), "b", text(raw)), "say", "add"), two -> {
                    put(r, s + "changed refused", two.has("why"));
                    ask("open", put(new JSONObject(), "b", b), three -> {
                        put(r, s + "opened again", d.equals(three.optString("d")));
                        ask("forget", put(new JSONObject(), "b", b), four -> ask("open", put(put(new JSONObject(), "b", b), "say", "add"), five -> {
                            put(r, s + "forgotten", five.optString("why"));
                            then.run();
                        }));
                    });
                });
            });
        });
    }

    private static JSONObject put(JSONObject o, String k, Object v) {
        try {
            return o.put(k, v);
        } catch (JSONException e) {
            return o;
        }
    }

    interface Told {
        void told(String why);
    }

    /* what only newer Androids have, kept apart so that older ones never meet it */
    @TargetApi(30)
    private static final class Newer {
        static final int EITHER = BiometricManager.Authenticators.BIOMETRIC_STRONG | BiometricManager.Authenticators.DEVICE_CREDENTIAL;

        @TargetApi(31)
        static boolean hard(KeyInfo i) {
            int l = i.getSecurityLevel();
            return l == KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT || l == KeyProperties.SECURITY_LEVEL_STRONGBOX || l == KeyProperties.SECURITY_LEVEL_UNKNOWN_SECURE;
        }

        static boolean can(Context c, int how) {
            try {
                BiometricManager m = c.getSystemService(BiometricManager.class);
                return m != null && m.canAuthenticate(how) == BiometricManager.BIOMETRIC_SUCCESS;
            } catch (RuntimeException e) {
                return false;
            }
        }

        static void ask(Activity at, String say, Told t) {
            new BiometricPrompt.Builder(at).setTitle("Lares").setDescription(say).setAllowedAuthenticators(EITHER).setConfirmationRequired(false).build()
                    .authenticate(new CancellationSignal(), at.getMainExecutor(), new BiometricPrompt.AuthenticationCallback() {
                        @Override
                        public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r) {
                            t.told("");
                        }

                        @Override
                        public void onAuthenticationError(int code, CharSequence words) {
                            t.told(code == BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT || code == BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT_PERMANENT ? "shut"
                                    : code == BiometricPrompt.BIOMETRIC_ERROR_NO_DEVICE_CREDENTIAL ? "unset" : "cancel");
                        }
                    });
        }
    }
}
