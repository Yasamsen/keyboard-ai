package com.yasamdev.keyboardai;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Klien HTTP untuk backend apk-ai (/api/chat, /api/solve, /api/verify-key). Panggil dari thread latar. */
final class Api {
    static class ApiException extends Exception {
        ApiException(String m) { super(m); }
    }

    static String normalize(String server) {
        String s = server == null ? "" : server.trim();
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        if (s.endsWith("/api")) s = s.substring(0, s.length() - 4);
        if (!s.isEmpty() && !s.startsWith("http")) s = "https://" + s;
        return s;
    }

    static JSONObject post(String server, String path, String key, JSONObject body) throws ApiException {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(normalize(server) + path).openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(15000);
            c.setReadTimeout(60000);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            if (key != null && !key.isEmpty()) c.setRequestProperty("X-Yasam-Key", key);
            byte[] out = body.toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = c.getOutputStream()) { os.write(out); }
            int code = c.getResponseCode();
            InputStream is = code >= 400 ? c.getErrorStream() : c.getInputStream();
            StringBuilder sb = new StringBuilder();
            if (is != null) {
                try (BufferedReader r = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = r.readLine()) != null) sb.append(line).append('\n');
                }
            }
            JSONObject json;
            try { json = new JSONObject(sb.toString()); } catch (Exception e) { json = new JSONObject(); }
            if (code >= 400) {
                String msg = json.optString("error", "");
                throw new ApiException(msg.isEmpty() ? "Server membalas kode " + code : msg);
            }
            return json;
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new ApiException("Tidak bisa terhubung ke server. Periksa internet dan alamat server.");
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** Tanya AI. Mengembalikan teks jawaban. */
    static String chat(String server, String key, String prompt) throws Exception {
        JSONObject m = new JSONObject().put("role", "user").put("content", prompt);
        JSONObject body = new JSONObject().put("messages", new org.json.JSONArray().put(m));
        return post(server, "/api/chat", key, body).optString("reply", "");
    }

    /** Scan soal dari teks layar dan/atau gambar (gambar khusus VIP). Mengembalikan jawaban siap tampil. */
    static String solve(String server, String key, String text, String imageB64) throws Exception {
        JSONObject body = new JSONObject().put("text", text == null ? "" : text);
        if (imageB64 != null) body.put("image", imageB64).put("mime", "image/jpeg");
        JSONObject res = post(server, "/api/solve", key, body);
        org.json.JSONArray items = res.optJSONArray("items");
        if (items == null || items.length() == 0) return "Tidak ada soal yang terdeteksi di layar.";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.length(); i++) {
            JSONObject it = items.getJSONObject(i);
            String ans = it.optString("answer", "");
            String type = it.optString("type", "");
            if ("mcq".equals(type)) {
                org.json.JSONArray opts = it.optJSONArray("options");
                if (opts != null) {
                    for (int k = 0; k < opts.length(); k++) {
                        JSONObject o = opts.getJSONObject(k);
                        if (o.optString("key").equalsIgnoreCase(ans)) { ans = ans + ". " + o.optString("text"); break; }
                    }
                }
            }
            sb.append(i + 1).append(". ").append(ans);
            String note = it.optString("note", "");
            if (!note.isEmpty()) sb.append("\n   ").append(note);
            if (i < items.length() - 1) sb.append('\n');
        }
        return sb.toString();
    }

    /** Cek key, mengembalikan "vip" atau "user". */
    static String verify(String server, String key) throws Exception {
        JSONObject res = post(server, "/api/verify-key", null, new JSONObject().put("key", key));
        return res.optString("tier", "user");
    }
}
