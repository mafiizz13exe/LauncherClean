package com.mafiizz.parcelai;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.time.LocalDate;

import static org.junit.Assert.*;

/** Valores fictícios no formato documentado pela Pluggy. */
public class FaturaTest {
    static final LocalDate TODAY = LocalDate.of(2027, 1, 2), DUE = LocalDate.of(2027, 1, 11);

    static JSONObject tx(double amount, String type, String forecast, String billId) throws Exception {
        JSONObject m = new JSONObject();
        if (forecast != null) m.put("billForecastDate", forecast);
        if (billId != null) m.put("billId", billId);
        return new JSONObject().put("amount", amount).put("type", type).put("date", "2026-12-20").put("description", "compra")
                .put("creditCardMetadata", m);
    }

    static JSONObject bill(String id, String due, double total) throws Exception {
        return new JSONObject().put("id", id).put("dueDate", due).put("totalAmount", total).put("minimumPaymentAmount", 10);
    }

    static JSONObject card() throws Exception { return new JSONObject().put("usado", 50000); }

    @Test public void abertaSomaParcelaDoMesSubtraiEstornoEIgnoraPagamento() throws Exception {
        JSONObject c = card();
        JSONArray t = new JSONArray()
                .put(tx(100.10, "DEBIT", "2027-01", null))
                .put(tx(50, "DEBIT", "2027-01", null))                  // parcela do mês
                .put(tx(50, "DEBIT", "2027-02", null))                  // parcela futura
                .put(tx(-20, "CREDIT", "2027-01", null))                // estorno
                .put(tx(-300, "CREDIT", "2027-01", null).put("operationType", "PAGAMENTO_FATURA"));
        Fatura.update(c, new JSONArray(), t, DUE, 0, TODAY);
        Fatura.State s = Fatura.of(c, TODAY);
        assertEquals(Fatura.Source.OPEN, s.source);
        assertEquals(13010, s.value);
        assertEquals(DUE, s.due);
        assertEquals(50000, c.getLong("usado"));
    }

    @Test public void mesDaPrevisaoECalibradoPelaFaturaAnterior() throws Exception {
        JSONObject c = card();
        // este banco prevê com o mês anterior ao vencimento
        JSONArray bills = new JSONArray().put(bill("b1", "2026-12-11", 80));
        JSONArray t = new JSONArray().put(tx(80, "DEBIT", "2026-11", "b1")).put(tx(33, "DEBIT", "2026-12", null))
                .put(tx(99, "DEBIT", "2027-01", null));
        Fatura.update(c, bills, t, DUE, 0, TODAY);
        assertEquals(3300, Fatura.of(c, TODAY).value);
    }

    @Test public void fechadaNaoSomaTransacoesDeNovo() throws Exception {
        JSONObject c = card();
        Fatura.update(c, new JSONArray().put(bill("b", "2027-01-10", 70)), new JSONArray().put(tx(70, "DEBIT", "2027-01", null)), DUE, 0, TODAY);
        Fatura.State s = Fatura.of(c, TODAY);
        assertEquals(Fatura.Source.CLOSED, s.source);
        assertEquals(7000, s.value);
        assertEquals(Long.valueOf(1000), s.minimum);
    }

    @Test public void semDadosELimiteUsadoNaoVemZero() throws Exception {
        JSONObject c = card().put("fatura", 0);
        Fatura.update(c, new JSONArray(), new JSONArray(), DUE, 0, TODAY);
        assertEquals(Fatura.Source.UNKNOWN, Fatura.of(c, TODAY).source);
    }

    @Test public void semComprasPodeSerZero() throws Exception {
        Fatura.State s = Fatura.of(new JSONObject().put("usado", 0), TODAY);
        assertEquals(Fatura.Source.ZERO, s.source);
        assertEquals(0, s.value);
    }

    @Test public void manualSobrevive() throws Exception {
        JSONObject c = card().put("fatura", 1234);
        Fatura.update(c, new JSONArray(), new JSONArray(), DUE, 0, TODAY);
        assertEquals(1234, Fatura.of(c, TODAY).value);
        assertEquals(Fatura.Source.MANUAL, Fatura.of(c, TODAY).source);
    }

    @Test public void semPrevisaoUsaODiaDeFechamento() throws Exception {
        JSONObject c = card();
        Fatura.update(c, new JSONArray(), new JSONArray().put(tx(45, "DEBIT", null, null)), DUE, 4, TODAY);
        assertEquals(4500, Fatura.of(c, TODAY).value);
    }

    @Test public void migraFaturaGravadaPorVersaoAntiga() throws Exception {
        JSONObject c = card().put("fatura", 900).put("data", "2027-01-10").put("auto", new JSONArray().put("limite").put("fatura"));
        assertTrue(Fatura.migrate(c));
        assertEquals(Fatura.Source.CLOSED, Fatura.of(c, TODAY).source);
        assertEquals(900, Fatura.of(c, TODAY).value);
        assertFalse(Fatura.migrate(c));
    }
}
