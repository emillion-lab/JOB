package lab.emillion.job;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * An AI of the person's own: the key goes from the phone straight to the chosen service, never through the AI Workshop.
 * The same rules as docs/ownkey.mjs. No Android classes; OwnKeyScreen asks for the key and keeps it.
 */
final class OwnKey {
    static final class Service {
        final String id, name, base, vendor, keys; final Pattern only; final String[] prefer;
        Service(String id, String name, String base, String vendor, String keys, String only, String... prefer) {
            this.id = id; this.name = name; this.base = base; this.vendor = vendor; this.keys = keys; this.only = Pattern.compile(only); this.prefer = prefer;
        }
    }
    static final Service[] SERVICES = {
        new Service("openai", "ChatGPT (OpenAI)", "https://api.openai.com/v1", "openai/", "https://platform.openai.com/api-keys", "^(gpt|o\\d|chatgpt)"),
        new Service("anthropic", "Claude (Anthropic)", "https://api.anthropic.com/v1", "anthropic/", "https://console.anthropic.com/settings/keys", ""),
        new Service("gemini", "Gemini (Google)", "https://generativelanguage.googleapis.com/v1beta/openai", "google/", "https://aistudio.google.com/apikey", "gem(ini|ma)"),
        new Service("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "", "https://openrouter.ai/keys", "", "gemma.*31b.*:free$", "(gemma|glm|nemotron).*:free$", ":free$"),
        new Service("groq", "Groq", "https://api.groq.com/openai/v1", null, "https://console.groq.com/keys", "", "gpt-oss-120b", "llama-3\\.3-70b"),
        new Service("mistral", "Mistral", "https://api.mistral.ai/v1", "mistralai/", "https://console.mistral.ai/api-keys", ""),
        new Service("deepseek", "DeepSeek", "https://api.deepseek.com", "deepseek/", "https://platform.deepseek.com/api_keys", ""),
        new Service("bggpt", "BgGPT (INSAIT)", "https://api.bggpt.ai/v1", null, "https://models.bggpt.ai", ""),
        new Service("other", "", "", null, "", ""),
    };
    static Service service(String id) { for (Service s : SERVICES) if (s.id.equals(id)) return s; return SERVICES[0]; }

    /** The service a key belongs to, when its beginning tells; otherwise "". */
    static String guess(String key) {
        return key.startsWith("sk-ant-") ? "anthropic" : key.startsWith("sk-or-") ? "openrouter" : key.startsWith("AIza") ? "gemini" : key.startsWith("gsk_") ? "groq"
            : key.matches("sk-(proj|svcacct|admin)-.*") ? "openai" : "";
    }

    /** code: bad_key | no_credit | too_fast | refused | empty | bad_address | no_models. */
    static final class Refusal extends IOException {
        final String code;
        Refusal(String code) { super(code); this.code = code; }
    }

    final String service, key, base; String model = "", second = ""; boolean freeFirst; List<Model> list = new ArrayList<>();
    OwnKey(String service, String key, String base) { this.service = service; this.key = key; this.base = base.replaceAll("/+$", ""); }

    static final class Model { final String id; final double cost; final long made; Model(String id, double cost, long made) { this.id = id; this.cost = cost; this.made = made; } }

    // ------------------------------------------------------------ the one in use
    private static volatile OwnKey mine;
    static OwnKey mine() { return mine; }
    static void use(OwnKey k) { mine = k; }

    String write() throws JSONException {
        JSONArray all = new JSONArray();
        for (Model m : list) all.put(new JSONObject().put("id", m.id).put("cost", m.cost));
        return new JSONObject().put("service", service).put("key", key).put("base", base).put("model", model).put("second", second).put("freeFirst", freeFirst).put("list", all).toString();
    }
    static OwnKey read(String text) {
        try {
            JSONObject o = new JSONObject(text);
            OwnKey k = new OwnKey(o.getString("service"), o.getString("key"), o.optString("base"));
            k.model = o.getString("model"); k.second = o.optString("second", k.model); k.freeFirst = o.optBoolean("freeFirst");
            JSONArray all = o.optJSONArray("list");
            for (int i = 0; all != null && i < all.length(); i++) k.list.add(new Model(all.getJSONObject(i).getString("id"), all.getJSONObject(i).optDouble("cost", -1), 0));
            return k;
        } catch (JSONException e) { return null; }
    }

    // ------------------------------------------------------------ which models there are
    private static final Pattern NOT_CHAT = Pattern.compile("image|audio|tts|speech|whisper|transcri|realtime|live|embed|moderation|guard|safety|cyber|codex|coder|instruct-0|ocr|vision|banana|omni|dall|sora|veo|imagen|lyria|robotics|computer|search|research|:batch|:tee|^~|-pro$|toolcall", Pattern.CASE_INSENSITIVE);
    private static final Pattern TINY = Pattern.compile("nano|tiny|lite\\b|(?<!\\d)[1-8](\\.\\d)?b\\b", Pattern.CASE_INSENSITIVE);
    private static final double LIMIT = 0.012;     // US dollars for one advertisement: the default choice never costs more

    private static String shortName(String id) {
        return id.toLowerCase(Locale.ROOT).replaceAll("^models/", "").replaceAll("^.*/", "").replaceAll("-(20\\d{6}|20\\d\\d-\\d\\d-\\d\\d)$", "").replace('.', '-');
    }

    /** Fills the list, newest first, and chooses the newest model of a known, modest price. Prices: the public list of OpenRouter. */
    void rank(List<String> ids, JSONArray prices) {
        Service s = service(service); boolean router = service.equals("openrouter");
        Map<String, JSONObject> known = new HashMap<>();
        for (int i = 0; s.vendor != null && i < prices.length(); i++) {
            JSONObject m = prices.optJSONObject(i); String id = m == null ? "" : m.optString("id");
            if (!id.isEmpty() && id.startsWith(s.vendor)) known.putIfAbsent(router ? id : shortName(id), m);
        }
        list = new ArrayList<>(); Set<String> seen = new HashSet<>();
        for (String raw : ids) {
            String id = raw.replaceAll("^models/", "");
            if (id.isEmpty() || NOT_CHAT.matcher(id).find() || !s.only.matcher(id).find() || !seen.add(id)) continue;
            JSONObject m = known.get(router ? id : shortName(id)), p = m == null ? null : m.optJSONObject("pricing");
            double cost = p == null ? -1 : p.optDouble("prompt", -1) * 4000 + p.optDouble("completion", -1) * 1200;   // one advertisement, in and out
            list.add(new Model(id, cost < 0 ? -1 : cost, m == null ? 0 : m.optLong("created")));
        }
        list.sort((a, b) -> a.made != b.made ? Long.compare(b.made, a.made) : a.id.length() - b.id.length());
        Set<Model> order = new LinkedHashSet<>();
        for (String wanted : s.prefer) for (Model m : list) if (Pattern.compile(wanted).matcher(m.id).find()) order.add(m);
        for (int round = 0; round < 2; round++) for (Model m : list) if (m.cost >= 0 && m.cost <= LIMIT && TINY.matcher(m.id).find() == (round == 1)) order.add(m);
        List<Model> best = new ArrayList<>(order);
        if (best.isEmpty()) best.addAll(list);
        model = best.isEmpty() ? "" : best.get(0).id;
        second = order.size() > 1 ? best.get(1).id : model;
    }

    void findModels() throws IOException, JSONException {
        if (service.equals("bggpt")) {
            model = "BgGPT-4-G4-31B"; second = "BgGPT-4-Q3.8-27B";
            list = new ArrayList<>(); list.add(new Model(model, -1, 0)); list.add(new Model(second, -1, 0));
            return;
        }
        if (!address().matches("https://[^\\s/]+.*")) throw new Refusal("bad_address");
        JSONArray data = call(address() + "/models" + (service.equals("anthropic") ? "?limit=100" : ""), null, true).optJSONArray("data"), prices = new JSONArray();
        List<String> ids = new ArrayList<>();
        for (int i = 0; data != null && i < data.length(); i++) ids.add(data.getJSONObject(i).optString("id"));
        if (service(service).vendor != null) try { prices = call("https://openrouter.ai/api/v1/models", null, false).optJSONArray("data"); } catch (IOException | JSONException ignored) { }   // only the prices are missing then
        rank(ids, prices == null ? new JSONArray() : prices);
        if (model.isEmpty()) throw new Refusal("no_models");
    }

    // ------------------------------------------------------------ one question
    private String address() { return service.equals("other") ? base : service(service).base; }

    String complete(String model, String system, String user) throws IOException, JSONException {
        JSONObject body = new JSONObject().put("model", model); JSONArray messages = new JSONArray(); String text;
        if (service.equals("anthropic")) {
            body.put("max_tokens", 6000).put("messages", messages.put(new JSONObject().put("role", "user").put("content", user)));
            if (!system.isEmpty()) body.put("system", system);
            StringBuilder out = new StringBuilder(); JSONArray parts = call(address() + "/messages", body, true).optJSONArray("content");
            for (int i = 0; parts != null && i < parts.length(); i++) if (parts.getJSONObject(i).optString("type").equals("text")) out.append(parts.getJSONObject(i).optString("text"));
            text = out.toString();
        } else {
            if (!system.isEmpty()) messages.put(new JSONObject().put("role", "system").put("content", system));
            messages.put(new JSONObject().put("role", "user").put("content", user));
            body.put("messages", messages).put(service.equals("openai") ? "max_completion_tokens" : "max_tokens", 6000);
            if (service.equals("bggpt")) body.put("temperature", 0.2);
            JSONArray choices = call(address() + "/chat/completions", body, true).optJSONArray("choices");
            JSONObject said = choices == null || choices.length() == 0 ? null : choices.getJSONObject(0).optJSONObject("message");
            text = said == null || said.isNull("content") ? "" : said.optString("content");
        }
        text = text.replaceAll("(?is)<think>.*?</think>", "").replaceAll("(?is)^.*</think>", "").trim();
        if (text.isEmpty()) throw new Refusal("empty");
        return text;
    }

    private JSONObject call(String url, JSONObject body, boolean withKey) throws IOException, JSONException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(15000); c.setReadTimeout(120000); c.setInstanceFollowRedirects(false);   // a key never follows a redirect
            c.setRequestProperty("Content-Type", "application/json");
            if (withKey && service.equals("anthropic")) { c.setRequestProperty("x-api-key", key); c.setRequestProperty("anthropic-version", "2023-06-01"); }
            else if (withKey) c.setRequestProperty("Authorization", "Bearer " + key);
            if (body != null) { c.setRequestMethod("POST"); c.setDoOutput(true); c.getOutputStream().write(body.toString().getBytes(StandardCharsets.UTF_8)); }
            int code = c.getResponseCode();
            String text = Ai.slurp(code < 400 ? c.getInputStream() : c.getErrorStream(), 6000000);
            if (code < 300) return new JSONObject(text);
            throw new Refusal(refusal(code, text));
        } finally { c.disconnect(); }
    }
    static String refusal(int code, String text) {
        String low = text.toLowerCase(Locale.ROOT);
        if (code == 402 || low.contains("insufficient_quota") || low.contains("credit balance") || low.contains("insufficient balance")) return "no_credit";
        if (code == 401 || code == 403 || code == 400 && Pattern.compile("api[ _]?key").matcher(low).find()) return "bad_key";
        return code == 429 ? "too_fast" : "refused";
    }
}
