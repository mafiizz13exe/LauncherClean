package com.mafiizz.parcelai;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Aplica o retorno da Pluggy nos dados locais. Regra: campo que não veio continua como estava. */
final class Sync {
    static Long cents(JSONObject o, String key) {
        if (o == null || o.isNull(key)) return null;
        double v = o.optDouble(key);
        return Double.isNaN(v) || Double.isInfinite(v) ? null : Math.round(v * 100);
    }

    private static LocalDate date(JSONObject o, String key) {
        if (o == null || o.isNull(key)) return null;
        String s = o.optString(key);
        try { return s.length() < 10 ? null : LocalDate.parse(s.substring(0, 10)); }
        catch (java.time.format.DateTimeParseException e) { return null; }
    }

    static void apply(JSONObject data, String bankId, JSONObject result, long now, LocalDate today) throws JSONException {
        JSONObject bank = null;
        JSONArray banks = data.getJSONArray("banks");
        for (int i = 0; i < banks.length(); i++)
            if (banks.getJSONObject(i).getString("id").equals(bankId)) bank = banks.getJSONObject(i);
        if (bank == null) return;

        JSONArray accounts = result.getJSONArray("accounts");
        long sum = 0;
        boolean hasBalance = false;
        List<JSONObject> lines = new ArrayList<>();
        for (int i = 0; i < accounts.length(); i++) {
            JSONObject a = accounts.getJSONObject(i);
            boolean credit = "CREDIT".equals(a.optString("type"));
            if (!credit && a.optString("currencyCode", "BRL").equals(bank.optString("moeda", "BRL"))) {
                Long b = cents(a, "balance");
                if (b != null) { sum += b; hasBalance = true; }
            }
            if (credit) card(data, bankId, a, result.optJSONObject("bills"), today);
            JSONObject tx = result.optJSONObject("tx");
            JSONArray list = tx == null ? null : tx.optJSONArray(a.getString("id"));
            for (int k = 0; list != null && k < list.length(); k++) {
                JSONObject t = list.getJSONObject(k);
                Long v = cents(t, "amount");
                LocalDate d = date(t, "date");
                if (v == null || d == null) continue;
                lines.add(new JSONObject().put("data", d.toString()).put("desc", t.optString("description"))
                        .put("valor", Math.abs(v)).put("entrada", "CREDIT".equals(t.optString("type")))
                        .put("cartao", credit).put("moeda", t.optString("currencyCode", "BRL")));
            }
        }
        if (hasBalance) { bank.put("saldo", sum); bank.put("quando", now); }
        bank.put("auto", true);
        bank.put("sync", now);
        if (result.has("updatedAt")) bank.put("pluggy", result.getString("updatedAt"));
        if (result.has("warning")) bank.put("erro", result.getString("warning"));
        else bank.remove("erro");

        if (result.optJSONObject("tx") != null && result.getJSONObject("tx").length() > 0) {
            Collections.sort(lines, (x, y) -> y.optString("data").compareTo(x.optString("data")));
            JSONArray keep = new JSONArray();
            for (int i = 0; i < lines.size() && i < 100; i++) keep.put(lines.get(i));
            if (data.optJSONObject("tx") == null) data.put("tx", new JSONObject());
            data.getJSONObject("tx").put(bankId, keep);
        }
    }

    private static void card(JSONObject data, String bankId, JSONObject a, JSONObject bills, LocalDate today) throws JSONException {
        JSONArray cards = data.getJSONArray("cards");
        String pid = a.getString("id"), digits = a.optString("number").replaceAll("\\D", "");
        String last = digits.length() >= 4 ? digits.substring(digits.length() - 4) : "";
        JSONObject card = null, byLast = null, blank = null;
        for (int i = 0; i < cards.length(); i++) {
            JSONObject c = cards.getJSONObject(i);
            if (pid.equals(c.optString("pluggy"))) card = c;
            if (!c.optString("bank").equals(bankId) || !c.optString("pluggy").isEmpty() || !c.optString("tipo").equals("Crédito")) continue;
            if (!last.isEmpty() && last.equals(c.optString("final"))) byLast = c;
            else if (c.optString("final").isEmpty() && blank == null) blank = c;
        }
        if (card == null) card = byLast != null ? byLast : blank;
        if (card == null) {
            card = new JSONObject().put("id", Store.id()).put("bank", bankId).put("tipo", "Crédito")
                    .put("nome", a.optString("name", "Cartão"));
            cards.put(card);
        }
        card.put("pluggy", pid);
        if (!last.isEmpty()) card.put("final", last);
        JSONObject cd = a.optJSONObject("creditData");
        if (cd != null && !cd.isNull("brand")) card.put("bandeira", cd.optString("brand"));

        List<String> auto = new ArrayList<>();
        Long limit = cents(cd, "creditLimit"), available = cents(cd, "availableCreditLimit"), used = cents(a, "balance");
        if (limit != null) { card.put("limite", limit); auto.add("limite"); }
        // No Open Finance, o "balance" do cartão é o limite usado (não é a fatura).
        if (limit != null && available != null) { card.put("usado", Math.max(0, limit - available)); auto.add("usado"); }
        else if (used != null) { card.put("usado", Math.max(0, used)); auto.add("usado"); }

        // Fatura: só a fechada que ainda não venceu. Fora disso, fica o valor que já estava.
        JSONArray list = bills == null ? null : bills.optJSONArray(pid);
        JSONObject current = null;
        LocalDate due = null;
        for (int i = 0; list != null && i < list.length(); i++) {
            JSONObject b = list.getJSONObject(i);
            LocalDate d = date(b, "dueDate");
            if (d == null || d.isBefore(today) || cents(b, "totalAmount") == null) continue;
            if (due == null || d.isBefore(due)) { due = d; current = b; }
        }
        if (current != null) {
            long total = cents(current, "totalAmount");
            JSONArray pays = current.optJSONArray("payments");
            for (int i = 0; pays != null && i < pays.length(); i++) {
                Long p = cents(pays.getJSONObject(i), "amount");
                if (p != null) total -= p;
            }
            if (due.toString().equals(card.optString("paga"))) total = 0; // você marcou como paga
            card.put("fatura", Math.max(0, total));
            if (total > 0) card.put("data", due.toString());
            else card.remove("data");
            auto.add("fatura");
        }
        if (due == null) due = date(cd, "balanceDueDate");
        if (due != null) card.put("venc", due.getDayOfMonth());
        card.put("auto", new JSONArray(auto));
    }
}
