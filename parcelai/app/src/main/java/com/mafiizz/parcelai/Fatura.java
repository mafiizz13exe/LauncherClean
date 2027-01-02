package com.mafiizz.parcelai;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * Fatura de um cartão. Três coisas diferentes: limite usado (nunca vira fatura), fatura FECHADA
 * (vem de /bills) e fatura ABERTA estimada (soma das transações do ciclo).
 * O valor manual fica em "fatura"/"data"; o automático em "auto*", sem apagar o manual.
 */
final class Fatura {
    enum Source { CLOSED, OPEN, MANUAL, ZERO, UNKNOWN }

    static final class State {
        final Source source;
        final long value;
        final LocalDate due; // null = desconhecido
        final Long minimum;
        State(Source s, long v, LocalDate d, Long m) { source = s; value = v; due = d; minimum = m; }
        boolean known() { return source != Source.UNKNOWN; }
    }

    private static LocalDate parse(String s) {
        try { return s == null || s.length() < 10 ? null : LocalDate.parse(s.substring(0, 10)); }
        catch (java.time.format.DateTimeParseException e) { return null; }
    }

    static State of(JSONObject card, LocalDate today) {
        String source = card.optString("autoFonte");
        LocalDate auto = parse(card.optString("autoData"));
        if (!source.isEmpty() && (auto == null || !auto.isBefore(today))) {
            Long min = card.has("autoMin") ? card.optLong("autoMin") : null;
            return new State(source.equals("fechada") ? Source.CLOSED : Source.OPEN, card.optLong("autoFatura"), auto, min);
        }
        long manual = card.optLong("fatura");
        if (manual > 0 || card.optBoolean("zeroInformado"))
            return new State(Source.MANUAL, manual, parse(card.optString("data")), null);
        if (card.optLong("usado") <= 0) return new State(Source.ZERO, 0, null, null);
        return new State(Source.UNKNOWN, 0, null, null);
    }

    /** Versões antigas gravavam a fatura da Pluggy no campo manual. */
    static boolean migrate(JSONObject card) throws JSONException {
        JSONArray auto = card.optJSONArray("auto");
        if (auto == null || card.has("autoFonte")) return false;
        for (int i = 0; i < auto.length(); i++) {
            if (!"fatura".equals(auto.optString(i))) continue;
            card.put("autoFonte", "fechada").put("autoFatura", card.optLong("fatura"));
            if (card.has("data")) card.put("autoData", card.getString("data"));
            card.remove("fatura");
            card.remove("data");
            auto.remove(i);
            return true;
        }
        return false;
    }

    private static boolean payment(JSONObject t) {
        JSONObject meta = t.optJSONObject("creditCardMetadata");
        String op = t.optString("operationType") + " " + (meta == null ? "" : meta.optString("operationType"));
        if (op.contains("PAGAMENTO")) return true;
        if (!"CREDIT".equals(t.optString("type"))) return false;
        return t.optString("category").equalsIgnoreCase("Credit card payment")
                || t.optString("description").toLowerCase(java.util.Locale.ROOT).matches(".*(pagamento (recebido|de fatura|da fatura|fatura|efetuado)).*");
    }

    /** Compra soma, estorno e crédito subtraem. Cada parcela é uma transação própria. */
    private static long signed(JSONObject t) {
        String key = t.isNull("amountInAccountCurrency") ? "amount" : "amountInAccountCurrency";
        Long v = Sync.cents(t, key);
        if (v == null) return 0;
        return "CREDIT".equals(t.optString("type")) ? -Math.abs(v) : Math.abs(v);
    }

    private static String meta(JSONObject t, String key) {
        JSONObject m = t.optJSONObject("creditCardMetadata");
        return m == null || m.isNull(key) ? "" : m.optString(key);
    }

    private static YearMonth month(String s) {
        try { return s.length() < 7 ? null : YearMonth.parse(s.substring(0, 7)); }
        catch (java.time.format.DateTimeParseException e) { return null; }
    }

    /**
     * Atualiza os campos auto* do cartão. bills/tx null = a consulta falhou (mantém o que havia).
     * predictedDue = vencimento do ciclo aberto, se conhecido; closeDay = fechamento (0 = não sei).
     */
    static void update(JSONObject card, JSONArray bills, JSONArray tx, LocalDate predictedDue, int closeDay, LocalDate today)
            throws JSONException {
        // 1) fatura fechada que ainda vai vencer
        JSONObject current = null;
        LocalDate due = null, lastDue = null;
        Map<String, LocalDate> billDue = new HashMap<>();
        int upcoming = 0;
        for (int i = 0; bills != null && i < bills.length(); i++) {
            JSONObject b = bills.getJSONObject(i);
            LocalDate d = parse(b.optString("dueDate"));
            if (d == null) continue;
            billDue.put(b.optString("id"), d);
            if (lastDue == null || d.isAfter(lastDue)) lastDue = d;
            if (d.isBefore(today) || Sync.cents(b, "totalAmount") == null) continue;
            upcoming++;
            if (due == null || d.isBefore(due)) { due = d; current = b; }
        }

        // 2) leitura das transações: meses já cobertos por fatura e diferença entre previsão e vencimento
        Map<Long, Integer> offsets = new HashMap<>();
        java.util.Set<YearMonth> covered = new java.util.HashSet<>();
        TreeMap<YearMonth, Long> open = new TreeMap<>();
        int total = 0, forecast = 0, unbilled = 0;
        for (int i = 0; tx != null && i < tx.length(); i++) {
            JSONObject t = tx.getJSONObject(i);
            total++;
            YearMonth m = month(meta(t, "billForecastDate"));
            if (m != null) forecast++;
            String billId = meta(t, "billId");
            if (!billId.isEmpty()) {
                if (m != null) {
                    covered.add(m);
                    LocalDate d = billDue.get(billId);
                    if (d != null) offsets.merge(ChronoUnit.MONTHS.between(m, YearMonth.from(d)), 1, Integer::sum);
                }
                continue;
            }
            unbilled++;
            if (m != null && !payment(t)) open.merge(m, signed(t), Long::sum);
        }
        Long offset = null;
        int best = 0;
        for (Map.Entry<Long, Integer> e : offsets.entrySet()) if (e.getValue() > best) { best = e.getValue(); offset = e.getKey(); }

        String diag = "Faturas recebidas: " + (bills == null ? "consulta falhou" : bills.length() + " (a vencer: " + upcoming + ")")
                + "\nTransações: " + (tx == null ? "consulta falhou" : total + " · com previsão: " + forecast + " · sem fatura: " + unbilled);
        for (Map.Entry<YearMonth, Long> e : open.tailMap(YearMonth.from(today).minusMonths(1), true).entrySet())
            diag += "\nPrevisto " + e.getKey() + ": " + Core.plain(e.getValue());

        if (current != null) {
            long value = Sync.cents(current, "totalAmount");
            JSONArray pays = current.optJSONArray("payments");
            for (int i = 0; pays != null && i < pays.length(); i++) {
                Long p = Sync.cents(pays.getJSONObject(i), "amount");
                if (p != null) value -= Math.abs(p);
            }
            if (due.toString().equals(card.optString("paga"))) value = 0;
            if (value > 0 || bills != null) {
                set(card, "fechada", Math.max(0, value), due, Sync.cents(current, "minimumPaymentAmount"));
                card.put("diag", diag + "\nFonte usada: fatura fechada");
                return;
            }
        }
        if (bills == null || tx == null) { // falha de consulta: não troca por dado pior
            card.put("diag", diag + "\nFonte usada: valor anterior mantido");
            return;
        }

        // 3) fatura aberta estimada
        YearMonth now = YearMonth.from(today), target = null;
        java.util.List<YearMonth> candidates = new java.util.ArrayList<>();
        for (YearMonth m : open.keySet()) if (!covered.contains(m) && !m.isBefore(now.minusMonths(1))) candidates.add(m);
        if (offset != null && predictedDue != null && candidates.contains(YearMonth.from(predictedDue).minusMonths(offset)))
            target = YearMonth.from(predictedDue).minusMonths(offset);
        else if (offset != null && lastDue != null && candidates.contains(YearMonth.from(lastDue).plusMonths(1).minusMonths(offset)))
            target = YearMonth.from(lastDue).plusMonths(1).minusMonths(offset);
        else if (candidates.contains(now)) target = now;
        else if (!candidates.isEmpty()) target = candidates.get(0);

        Long estimate = target == null ? null : Math.max(0, open.get(target));
        String rule = target == null ? "" : "previsão " + target;

        // Sem billForecastDate: soma o que caiu entre o último fechamento e o próximo (dia informado no cartão).
        if (forecast == 0 && closeDay > 0) {
            LocalDate next = Core.nextDay(today, closeDay), previous = Core.nextDay(next.minusMonths(1).minusDays(3), closeDay);
            long sum = 0;
            int found = 0;
            for (int i = 0; i < tx.length(); i++) {
                JSONObject t = tx.getJSONObject(i);
                LocalDate d = parse(t.optString("date"));
                if (d == null || !d.isAfter(previous) || d.isAfter(next) || !meta(t, "billId").isEmpty() || payment(t)) continue;
                sum += signed(t);
                found++;
            }
            if (found > 0) { estimate = Math.max(0, sum); rule = "datas entre fechamentos"; }
        }

        if (estimate != null) {
            set(card, "estimada", estimate, predictedDue, null);
            card.put("diag", diag + "\nFonte usada: estimativa (" + rule + ")");
        } else {
            clear(card);
            card.put("diag", diag + "\nFonte usada: nenhuma (não informada ou manual)");
        }
    }

    private static void set(JSONObject card, String source, long value, LocalDate due, Long minimum) throws JSONException {
        clear(card);
        card.put("autoFonte", source).put("autoFatura", value);
        if (due != null) card.put("autoData", due.toString());
        if (minimum != null) card.put("autoMin", (long) minimum);
    }

    static void clear(JSONObject card) {
        for (String k : new String[]{"autoFonte", "autoFatura", "autoData", "autoMin"}) card.remove(k);
    }
}
