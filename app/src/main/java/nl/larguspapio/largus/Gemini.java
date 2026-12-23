package nl.larguspapio.largus;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** The cloud side: conversation, looking at a video, and the voice. Used only when a key is set. */
final class Gemini {
    static final String MIND = "gemini-3.8-flash", VOICE = "gemini-3.8-flash-tts";
    private static final String BASE = "https://generativelanguage.googleapis.com/v1beta/";
    private final String key;
    Gemini(String key) { this.key = key; }

    String answer(String prompt, String type, String data, String mime) throws IOException {
        try {
            JSONArray input = new JSONArray().put(new JSONObject().put("type", "text").put("text", prompt));
            if (data != null) input.put(new JSONObject().put("type", type).put("data", data).put("mime_type", mime));
            String text = collect(post("interactions", new JSONObject().put("model", MIND).put("input", input)), "text", "text");
            if (text.isEmpty()) throw new IOException("The answer came back empty");
            return text.trim();
        } catch (JSONException e) { throw new IOException("The answer could not be read", e); }
    }

    /** A voice made from a description. Gives its id. */
    String makeVoice(String name, String description) throws IOException {
        try {
            JSONObject voice = new JSONObject().put("model", VOICE).put("type", "prompted").put("display_name", name).put("prompted", new JSONObject().put("input", description).put("gender", "male").put("language_code", "en-US"));
            String id = post("voices", new JSONObject().put("store", true).put("voice", voice)).optString("id");
            if (id.isEmpty()) throw new IOException("No voice came back");
            return id;
        } catch (JSONException e) { throw new IOException(e); }
    }

    /** WAV as base64. */
    String speak(String text, String voice) throws IOException {
        try {
            JSONObject turn = new JSONObject().put("type", "user_input").put("content", new JSONArray().put(new JSONObject().put("type", "text").put("text", text)));
            String data = collect(post("interactions", new JSONObject().put("model", VOICE).put("input", new JSONArray().put(turn)).put("response_format", new JSONObject().put("type", "audio")).put("generation_config", new JSONObject().put("speech_config", new JSONArray().put(new JSONObject().put("voice", voice))))), "audio", "data");
            if (data.isEmpty()) throw new IOException("No sound came back");
            return data;
        } catch (JSONException e) { throw new IOException(e); }
    }

    /** From steps[] of type model_output: the field of each content part of the type that is asked for. */
    static String collect(JSONObject answer, String type, String field) {
        StringBuilder out = new StringBuilder();
        JSONArray steps = answer.optJSONArray("steps");
        for (int i = 0; steps != null && i < steps.length(); i++) {
            JSONObject step = steps.optJSONObject(i);
            if (step == null || !"model_output".equals(step.optString("type"))) continue;
            JSONArray content = step.optJSONArray("content");
            for (int j = 0; content != null && j < content.length(); j++) { JSONObject c = content.optJSONObject(j); if (c != null && type.equals(c.optString("type"))) out.append(c.optString(field)); }
        }
        return out.length() > 0 ? out.toString() : "text".equals(type) ? answer.optString("output_text") : "";
    }

    private JSONObject post(String path, JSONObject body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(BASE + path).openConnection();
        try {
            c.setConnectTimeout(15000); c.setReadTimeout(90000); c.setRequestMethod("POST"); c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json"); c.setRequestProperty("x-goog-api-key", key);
            byte[] b = body.toString().getBytes(StandardCharsets.UTF_8); c.setFixedLengthStreamingMode(b.length); c.getOutputStream().write(b);
            int code = c.getResponseCode();
            if (code / 100 != 2) throw new IOException(code == 400 || code == 401 || code == 403 ? "Google refused the key or the request (" + code + ")." : code == 429 ? "The free limit for now is used up. Try again later." : "Google answered with error " + code + ".");
            return new JSONObject(new String(read(c.getInputStream(), 30_000_000), StandardCharsets.UTF_8));
        } catch (JSONException e) { throw new IOException("The answer could not be read", e); } finally { c.disconnect(); }
    }

    static byte[] read(InputStream in, int most) throws IOException {
        try (InputStream s = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(); byte[] b = new byte[16384];
            for (int n; (n = s.read(b)) > 0; ) { out.write(b, 0, n); if (out.size() > most) throw new IOException("The file is too large"); }
            return out.toByteArray();
        }
    }
}
