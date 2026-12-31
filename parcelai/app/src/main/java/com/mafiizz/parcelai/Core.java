package com.mafiizz.parcelai;

import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Regras puras (sem Android), testadas em tests/CoreTest.java. Dinheiro sempre em centavos. */
public final class Core {
    public static final DateTimeFormatter BR = DateTimeFormatter.ofPattern("dd/MM/uuuu").withResolverStyle(ResolverStyle.STRICT);

    public static Long parseMoney(String s) {
        if (s == null) return null;
        s = s.replaceAll("[R$\\s\\u00A0]", "");
        if (s.isEmpty()) return null;
        if (s.contains(",")) s = s.replace(".", "").replace(',', '.');
        else if (s.matches("-?\\d{1,3}(\\.\\d{3})+")) s = s.replace(".", "");
        if (!s.matches("-?\\d{1,11}(\\.\\d{1,2})?")) throw new IllegalArgumentException("Valor inválido: " + s);
        return new java.math.BigDecimal(s).movePointRight(2).longValueExact();
    }

    public static String money(long cents, String currency) {
        NumberFormat f = NumberFormat.getCurrencyInstance(new Locale("pt", "BR"));
        try { f.setCurrency(java.util.Currency.getInstance(currency)); }
        catch (IllegalArgumentException e) { return currency + " " + plain(cents); }
        return f.format(cents / 100.0);
    }

    public static String plain(long cents) {
        return (cents < 0 ? "-" : "") + Math.abs(cents) / 100 + "," + String.format(Locale.ROOT, "%02d", Math.abs(cents) % 100);
    }

    static LocalDate nextDay(LocalDate from, int day) {
        LocalDate d = from.withDayOfMonth(Math.min(day, from.lengthOfMonth()));
        if (d.isBefore(from)) {
            LocalDate m = from.plusMonths(1);
            d = m.withDayOfMonth(Math.min(day, m.lengthOfMonth()));
        }
        return d;
    }

    /** Vencimento de uma compra feita em 'buy'. Fechamento 0 = não informado. */
    public static LocalDate dueFor(LocalDate buy, int close, int due) {
        if (due < 1) return null;
        if (close < 1) return nextDay(buy, due);
        return nextDay(nextDay(buy, close).plusDays(1), due);
    }

    /** Parcela pela tabela Price; taxa em % ao mês. */
    public static long installment(long value, double ratePct, int n) {
        double i = ratePct / 100.0;
        if (i <= 0) return (value + n - 1) / n;
        return Math.round(value * i / (1 - Math.pow(1 + i, -n)));
    }

    public static int crc16(String s) {
        int crc = 0xFFFF;
        for (byte b : s.getBytes(java.nio.charset.StandardCharsets.UTF_8)) {
            crc ^= (b & 0xFF) << 8;
            for (int i = 0; i < 8; i++) crc = (crc & 0x8000) != 0 ? ((crc << 1) ^ 0x1021) & 0xFFFF : (crc << 1) & 0xFFFF;
        }
        return crc;
    }

    static Map<String, String> tlv(String s) {
        Map<String, String> m = new HashMap<>();
        int p = 0;
        while (p < s.length()) {
            if (p + 4 > s.length()) throw new IllegalArgumentException("Código Pix incompleto");
            String id = s.substring(p, p + 2);
            int len = Integer.parseInt(s.substring(p + 2, p + 4));
            if (len < 0 || p + 4 + len > s.length()) throw new IllegalArgumentException("Código Pix incompleto");
            m.put(id, s.substring(p + 4, p + 4 + len));
            p += 4 + len;
        }
        return m;
    }

    public static final class Pix {
        public String key = "", name = "", url = "";
        public Long value;
    }

    public static Pix parseBrCode(String code) {
        code = code.trim();
        if (!code.startsWith("000201") || code.length() < 12 || !code.substring(code.length() - 8, code.length() - 4).equals("6304"))
            throw new IllegalArgumentException("Não é um código Pix válido");
        String crc = String.format(Locale.ROOT, "%04X", crc16(code.substring(0, code.length() - 4)));
        if (!crc.equalsIgnoreCase(code.substring(code.length() - 4)))
            throw new IllegalArgumentException("Código Pix corrompido (CRC não confere)");
        Map<String, String> m = tlv(code);
        Pix p = new Pix();
        boolean pix = false;
        for (int id = 26; id <= 51; id++) {
            String v = m.get(String.valueOf(id));
            if (v == null) continue;
            Map<String, String> sub = tlv(v);
            if ("br.gov.bcb.pix".equalsIgnoreCase(sub.get("00"))) {
                pix = true;
                if (sub.containsKey("01")) p.key = sub.get("01");
                if (sub.containsKey("25")) p.url = sub.get("25");
            }
        }
        if (!pix) throw new IllegalArgumentException("QR Code não é de Pix");
        if (m.containsKey("59")) p.name = m.get("59");
        if (m.containsKey("54")) {
            Long v = parseMoney(m.get("54"));
            if (v != null && v > 0) p.value = v;
        }
        return p;
    }
}
