package com.mafiizz.parcelai;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Assume;
import org.junit.Test;

import java.time.LocalDate;

import static org.junit.Assert.*;

/** Respostas simuladas seguindo o formato da documentação da Pluggy. */
public class PluggyTest {
    static final LocalDate TODAY = LocalDate.of(2026, 12, 31);

    static Pluggy fake(int accountsCode) throws Exception {
        Pluggy p = new Pluggy((method, url, key, body) -> {
            String path = url.substring(Pluggy.BASE.length());
            if (path.equals("/auth")) return new Pluggy.Response(200, "{\"apiKey\":\"k\"}");
            assertEquals("GET", method);
            assertEquals("k", key);
            if (path.startsWith("/items/")) return new Pluggy.Response(200, "{\"status\":\"UPDATED\",\"error\":null}");
            if (path.startsWith("/accounts")) return new Pluggy.Response(accountsCode, "{\"results\":["
                    + "{\"id\":\"a\",\"type\":\"BANK\",\"balance\":120.5,\"currencyCode\":\"BRL\"},"
                    + "{\"id\":\"c\",\"type\":\"CREDIT\",\"balance\":100,\"number\":\"1234\",\"name\":\"Gold\","
                    + "\"creditData\":{\"creditLimit\":930,\"availableCreditLimit\":800,\"balanceDueDate\":null}}]}");
            if (path.startsWith("/bills")) return new Pluggy.Response(200,
                    "{\"totalPages\":1,\"results\":[{\"dueDate\":\"2027-01-10T00:00:00.000Z\",\"totalAmount\":50.25,\"payments\":[]}]}");
            if (path.startsWith("/v2/transactions")) return new Pluggy.Response(200,
                    "{\"results\":[{\"date\":\"2026-12-20T00:00:00Z\",\"description\":\"x\",\"amount\":-10,\"type\":\"DEBIT\"}],\"next\":null}");
            throw new AssertionError("endpoint inesperado: " + path);
        });
        p.auth("id", "secret");
        return p;
    }

    static JSONObject data() throws Exception {
        JSONObject d = new JSONObject();
        d.put("banks", new JSONArray().put(new JSONObject().put("id", "b").put("moeda", "BRL")));
        d.put("cards", new JSONArray().put(new JSONObject().put("id", "m").put("bank", "b").put("tipo", "Crédito")
                .put("limite", 1).put("fatura", 7)));
        return d;
    }

    @Test public void atualizaSaldoECartaoManualExistente() throws Exception {
        JSONObject d = data();
        Sync.apply(d, "b", fake(200).fetch("item", TODAY), 5L, TODAY);
        assertEquals(12050, d.getJSONArray("banks").getJSONObject(0).getLong("saldo"));
        assertEquals(1, d.getJSONArray("cards").length());
        JSONObject c = d.getJSONArray("cards").getJSONObject(0);
        assertEquals(93000, c.getLong("limite"));
        assertEquals(13000, c.getLong("usado"));
        assertEquals(5025, c.getLong("autoFatura"));
        assertEquals(7, c.getLong("fatura")); // manual preservado
        assertEquals("2027-01-10", c.getString("autoData"));
        assertEquals(2, d.getJSONObject("tx").getJSONArray("b").length());
    }

    @Test public void camposAusentesMantemValorManual() throws Exception {
        JSONObject d = data();
        JSONObject r = new JSONObject().put("accounts", new JSONArray()
                .put(new JSONObject().put("id", "c").put("type", "CREDIT").put("balance", JSONObject.NULL)));
        d.getJSONArray("banks").getJSONObject(0).put("saldo", 99);
        Sync.apply(d, "b", r, 5L, TODAY);
        JSONObject c = d.getJSONArray("cards").getJSONObject(0);
        assertEquals(1, c.getLong("limite"));
        assertEquals(7, c.getLong("fatura"));
        assertEquals(99, d.getJSONArray("banks").getJSONObject(0).getLong("saldo"));
    }

    @Test public void autorizacaoExpiradaNaoMexeNosDados() throws Exception {
        try { fake(403).fetch("item", TODAY); fail(); }
        catch (Pluggy.Failure e) { assertTrue(e.getMessage().contains("Reconecte")); }
    }

    /** Só roda se os secrets do Sandbox existirem. */
    @Test public void sandboxReal() throws Exception {
        String id = System.getenv("PLUGGY_CLIENT_ID"), secret = System.getenv("PLUGGY_CLIENT_SECRET"),
                item = System.getenv("PLUGGY_SANDBOX_ITEM_ID");
        Assume.assumeTrue(id != null && !id.isEmpty() && item != null && !item.isEmpty());
        Pluggy p = new Pluggy(Pluggy.network());
        p.auth(id, secret);
        JSONObject d = data();
        Sync.apply(d, "b", p.fetch(item, LocalDate.now()), 5L, LocalDate.now());
        assertTrue(d.getJSONArray("banks").getJSONObject(0).getBoolean("auto"));
    }
}
