package com.mafiizz.parcelai;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.ByteArrayOutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

/**
 * Cliente SOMENTE LEITURA da API da Pluggy. O único POST é o /auth.
 * Docs: docs.pluggy.ai (accounts, bills, v2/transactions, items).
 */
final class Pluggy {
    static final String BASE = "https://api.pluggy.ai";

    static final class Response {
        final int code;
        final String body;
        Response(int code, String body) { this.code = code; this.body = body; }
    }

    interface Http { Response call(String method, String url, String apiKey, String body) throws IOException; }

    /** Mensagem pronta para mostrar na tela; nunca contém credenciais. */
    static final class Failure extends Exception {
        Failure(String m) { super(m); }
    }

    private final Http http;
    private String apiKey;

    Pluggy(Http http) { this.http = http; }

    static Http network() {
        return (method, url, key, body) -> {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            try {
                c.setRequestMethod(method);
                c.setConnectTimeout(20000);
                c.setReadTimeout(30000);
                c.setInstanceFollowRedirects(false);
                c.setRequestProperty("Accept", "application/json");
                if (key != null) c.setRequestProperty("X-API-KEY", key);
                if (body != null) {
                    c.setDoOutput(true);
                    c.setRequestProperty("Content-Type", "application/json");
                    try (OutputStream o = c.getOutputStream()) { o.write(body.getBytes(StandardCharsets.UTF_8)); }
                }
                int code = c.getResponseCode();
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                try (InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream()) {
                    byte[] buf = new byte[8192];
                    if (in != null) for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                }
                return new Response(code, out.toString("UTF-8"));
            } finally {
                c.disconnect();
            }
        };
    }

    void auth(String clientId, String secret) throws Failure {
        try {
            Response r = http.call("POST", BASE + "/auth", null,
                    new JSONObject().put("clientId", clientId).put("clientSecret", secret).toString());
            if (r.code >= 400 && r.code < 500 && r.code != 429)
                throw new Failure("Client ID ou Client Secret recusados. Confira no Pluggy Passport.");
            check(r.code);
            apiKey = new JSONObject(r.body).getString("apiKey");
        } catch (IOException e) {
            throw new Failure("Sem conexão com a Pluggy.");
        } catch (JSONException e) {
            throw new Failure("Resposta inesperada da Pluggy.");
        }
    }

    private static void check(int code) throws Failure {
        if (code == 401 || code == 403) throw new Failure("Autorização expirada ou sem acesso. Reconecte no Pluggy Passport.");
        if (code == 404) throw new Failure("Conexão não encontrada. Confira o itemId.");
        if (code == 429) throw new Failure("Limite de requisições. Tente mais tarde.");
        if (code >= 300) throw new Failure("Erro da Pluggy (" + code + ").");
    }

    private JSONObject get(String path) throws Failure {
        try {
            Response r = http.call("GET", BASE + path, apiKey, null);
            check(r.code);
            return new JSONObject(r.body);
        } catch (IOException e) {
            throw new Failure("Sem conexão com a Pluggy.");
        } catch (JSONException e) {
            throw new Failure("Resposta inesperada da Pluggy.");
        }
    }

    private static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8"); }
        catch (java.io.UnsupportedEncodingException e) { throw new AssertionError(e); }
    }

    /** {accounts, bills:{contaId:[]}, tx:{contaId:[]}, updatedAt?, warning?} */
    JSONObject fetch(String itemId, LocalDate today) throws Failure {
        try {
            JSONObject out = new JSONObject();
            try {
                JSONObject item = get("/items/" + enc(itemId));
                JSONObject error = item.optJSONObject("error");
                if ("LOGIN_ERROR".equals(item.optString("status"))
                        || (error != null && "USER_AUTHORIZATION_EXPIRED".equals(error.optString("code"))))
                    throw new Failure("Autorização expirada. Reconecte este banco no Pluggy Passport.");
                if (!item.isNull("lastUpdatedAt")) out.put("updatedAt", item.optString("lastUpdatedAt"));
            } catch (Failure f) {
                if (f.getMessage().startsWith("Autorização expirada. Reconecte este")) throw f;
                // O status do item é só complemento: se não vier, segue para as contas.
            }
            JSONArray accounts = get("/accounts?itemId=" + enc(itemId)).optJSONArray("results");
            if (accounts == null || accounts.length() == 0)
                throw new Failure("Nenhuma conta retornada. Reconecte no Pluggy Passport e confira o Acesso via API.");
            out.put("accounts", accounts);
            JSONObject bills = new JSONObject(), tx = new JSONObject();
            for (int i = 0; i < accounts.length(); i++) {
                JSONObject a = accounts.getJSONObject(i);
                String id = a.getString("id");
                if ("CREDIT".equals(a.optString("type"))) {
                    try {
                        JSONArray all = new JSONArray();
                        for (int page = 1, pages = 1; page <= pages && page <= 5; page++) {
                            JSONObject r = get("/bills?accountId=" + enc(id) + "&page=" + page);
                            pages = r.optInt("totalPages", 1);
                            JSONArray res = r.optJSONArray("results");
                            for (int k = 0; res != null && k < res.length(); k++) all.put(res.get(k));
                        }
                        bills.put(id, all);
                    } catch (Failure f) {
                        out.put("warning", "Fatura não veio: " + f.getMessage());
                    }
                }
                try {
                    JSONArray all = new JSONArray();
                    // cartão: 12 meses, para achar parcelas antigas que caem na fatura atual
                    int days = "CREDIT".equals(a.optString("type")) ? 365 : 30;
                    String query = "?accountId=" + enc(id) + "&dateFrom=" + today.minusDays(days);
                    int page;
                    for (page = 0; query != null && page < 20; page++) {
                        JSONObject r = get("/v2/transactions" + query);
                        JSONArray res = r.optJSONArray("results");
                        for (int k = 0; res != null && k < res.length(); k++) all.put(res.get(k));
                        query = r.isNull("next") ? null : r.optString("next");
                        if (query != null && !query.startsWith("?")) query = null;
                    }
                    if (query != null) throw new Failure("Extrato grande demais para ler por completo.");
                    tx.put(id, all);
                } catch (Failure f) {
                    out.put("warning", "Extrato não veio: " + f.getMessage());
                }
            }
            return out.put("bills", bills).put("tx", tx);
        } catch (JSONException e) {
            throw new Failure("Resposta inesperada da Pluggy.");
        }
    }
}
