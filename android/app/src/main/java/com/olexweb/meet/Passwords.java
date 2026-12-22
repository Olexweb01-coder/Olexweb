package com.olexweb.meet;

import android.content.Context;
import android.util.Base64;

import org.json.JSONObject;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Signing in with a password without the password leaving the phone: the phone turns it into a key (scrypt, RFC 7914) and
 * sends only that, exactly as the website does (lib/meet/scrypt-client.js). An older Meet server doesn't know this yet;
 * it says so when asked for the salt, and then the password is sent as before (over HTTPS).
 */
final class Passwords {
    static final String PATH = "/api/meet/email";
    private static final int N = 16384, R = 8, P = 1;
    private static final Set<String> COMMON = new HashSet<>(Arrays.asList("password", "password1", "12345678", "123456789", "1234567890", "qwerty123",
        "iloveyou", "abc12345", "password123", "11111111", "00000000", "olexweb123"));

    static boolean in(String path, JSONObject body) { return PATH.equals(path) && body != null && body.has("password"); }

    /** Sends a sign-in, sign-up or password reset. Runs on a background thread. */
    static JSONObject send(Context c, JSONObject body) throws Exception {
        String email = body.optString("email"), pw = body.optString("password");
        JSONObject s;
        try {
            s = Api.send(c, PATH, new JSONObject().put("action", "salt").put("email", email), null);
        } catch (Api.Refused e) {
            if (e.status == 400 && "Unknown action.".equals(e.getMessage())) return Api.send(c, PATH, body, null);   // an older server
            throw e;
        }
        JSONObject b = new JSONObject(body.toString());
        b.remove("password");
        if (!"password".equals(body.optString("action"))) {                       // a new password: a fresh salt and its key
            check(pw, email);
            fresh(b, pw, "key");
            return Api.send(c, PATH, b, null);
        }
        String key = key(pw, s.getString("salt"), s.optInt("N", N), s.optInt("r", R), s.optInt("p", P));
        JSONObject r = Api.send(c, PATH, b.put("key", key), null);
        if (r.optBoolean("renew")) {                                              // an older password: give it a fresh salt
            try { Api.send(c, PATH, fresh(new JSONObject().put("action", "renew").put("key", key), pw, "newKey"), r.optString("token")); } catch (Exception ignored) { }
        }
        return r;
    }

    private static JSONObject fresh(JSONObject b, String pw, String name) throws Exception {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        String s = Base64.encodeToString(salt, Base64.NO_WRAP);
        return b.put("salt", s).put(name, key(pw, s, N, R, P));
    }

    // the server never sees the password, so it is checked here
    private static void check(String pw, String email) throws Api.Refused {
        String low = pw.toLowerCase(Locale.ROOT), e = email.trim().toLowerCase(Locale.ROOT);
        if (pw.length() < 8) throw new Api.Refused("Use at least 8 characters for your password.", 400);
        if (pw.length() > 200) throw new Api.Refused("That password is too long.", 400);
        if (COMMON.contains(low) || low.equals(e) || low.equals(e.split("@")[0])) throw new Api.Refused("That password is too easy to guess. Try a longer one.", 400);
    }

    static String key(String pw, String salt64, int n, int r, int p) throws Exception {
        if (n < 2 || n > 65536 || Integer.bitCount(n) != 1 || r < 1 || r > 16 || p < 1 || p > 4) throw new Api.Refused("Something went wrong. Try again.", 0);
        byte[] secret = pw.getBytes("UTF-8");
        int w = 32 * r;
        byte[] all = derive(secret, Base64.decode(salt64, Base64.DEFAULT), p * 128 * r);
        int[] v = new int[n * w], y = new int[w], t = new int[16], b = new int[w];
        for (int q = 0; q < p; q++) {
            ByteBuffer block = ByteBuffer.wrap(all, q * 128 * r, 128 * r).slice().order(ByteOrder.LITTLE_ENDIAN);
            block.asIntBuffer().get(b);
            for (int i = 0; i < n; i++) { System.arraycopy(b, 0, v, i * w, w); mix(b, r, y, t); }
            for (int i = 0; i < n; i++) {
                int j = (b[w - 16] & (n - 1)) * w;
                for (int k = 0; k < w; k++) b[k] ^= v[j + k];
                mix(b, r, y, t);
            }
            block.asIntBuffer().put(b);
        }
        return Base64.encodeToString(derive(secret, all, 64), Base64.NO_WRAP);
    }

    // PBKDF2-HMAC-SHA256, one round
    private static byte[] derive(byte[] secret, byte[] salt, int len) throws Exception {
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(secret.length == 0 ? new byte[1] : secret, "HmacSHA256"));
        byte[] out = new byte[len];
        for (int i = 1, at = 0; at < len; i++, at += 32) {
            m.update(salt);
            byte[] u = m.doFinal(new byte[] { (byte) (i >>> 24), (byte) (i >>> 16), (byte) (i >>> 8), (byte) i });
            System.arraycopy(u, 0, out, at, Math.min(32, len - at));
        }
        return out;
    }

    private static void mix(int[] b, int r, int[] y, int[] t) {
        System.arraycopy(b, 32 * r - 16, t, 0, 16);
        for (int i = 0; i < 2 * r; i++) {
            for (int k = 0; k < 16; k++) t[k] ^= b[i * 16 + k];
            salsa(t);
            System.arraycopy(t, 0, y, ((i >> 1) + (i & 1) * r) * 16, 16);
        }
        System.arraycopy(y, 0, b, 0, 32 * r);
    }

    private static int rot(int a, int n) { return Integer.rotateLeft(a, n); }
    private static void salsa(int[] x) {
        int a = x[0], b = x[1], c = x[2], d = x[3], e = x[4], f = x[5], g = x[6], h = x[7], i = x[8], j = x[9], k = x[10], l = x[11], m = x[12], n = x[13], o = x[14], p = x[15];
        for (int z = 0; z < 4; z++) {
            e ^= rot(a + m, 7); i ^= rot(e + a, 9); m ^= rot(i + e, 13); a ^= rot(m + i, 18);
            j ^= rot(f + b, 7); n ^= rot(j + f, 9); b ^= rot(n + j, 13); f ^= rot(b + n, 18);
            o ^= rot(k + g, 7); c ^= rot(o + k, 9); g ^= rot(c + o, 13); k ^= rot(g + c, 18);
            d ^= rot(p + l, 7); h ^= rot(d + p, 9); l ^= rot(h + d, 13); p ^= rot(l + h, 18);
            b ^= rot(a + d, 7); c ^= rot(b + a, 9); d ^= rot(c + b, 13); a ^= rot(d + c, 18);
            g ^= rot(f + e, 7); h ^= rot(g + f, 9); e ^= rot(h + g, 13); f ^= rot(e + h, 18);
            l ^= rot(k + j, 7); i ^= rot(l + k, 9); j ^= rot(i + l, 13); k ^= rot(j + i, 18);
            m ^= rot(p + o, 7); n ^= rot(m + p, 9); o ^= rot(n + m, 13); p ^= rot(o + n, 18);
        }
        x[0] += a; x[1] += b; x[2] += c; x[3] += d; x[4] += e; x[5] += f; x[6] += g; x[7] += h; x[8] += i; x[9] += j; x[10] += k; x[11] += l; x[12] += m; x[13] += n; x[14] += o; x[15] += p;
    }
}
