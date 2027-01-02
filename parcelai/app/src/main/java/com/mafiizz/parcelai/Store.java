package com.mafiizz.parcelai;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Um JSON criptografado com AES-GCM; a chave fica no Android Keystore e não sai do aparelho. */
final class Store {
    private static File file(Context c) { return new File(c.getFilesDir(), "dados.bin"); }
    // Credenciais da Pluggy em arquivo separado: não entram no backup JSON.
    private static File secretFile(Context c) { return new File(c.getFilesDir(), "pluggy.bin"); }

    private static SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (!ks.containsAlias("parcelai")) {
            KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            g.init(new KeyGenParameterSpec.Builder("parcelai", KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            g.generateKey();
        }
        return (SecretKey) ks.getKey("parcelai", null);
    }

    static JSONObject load(Context c) throws Exception {
        return file(c).exists() ? read(file(c)) : seed();
    }

    static JSONObject loadPluggy(Context c) throws Exception {
        return secretFile(c).exists() ? read(secretFile(c)) : new JSONObject().put("items", new JSONArray());
    }

    static void deletePluggy(Context c) {
        if (secretFile(c).exists() && !secretFile(c).delete()) throw new IllegalStateException("Não foi possível apagar");
    }

    static void save(Context c, JSONObject d) { write(c, file(c), d); }
    static void savePluggy(Context c, JSONObject d) { write(c, secretFile(c), d); }

    private static JSONObject read(File f) throws Exception {
        byte[] all = Files.readAllBytes(f.toPath());
        Cipher ci = Cipher.getInstance("AES/GCM/NoPadding");
        ci.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Arrays.copyOfRange(all, 0, 12)));
        return new JSONObject(new String(ci.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8));
    }

    private static void write(Context c, File target, JSONObject d) {
        try {
            Cipher ci = Cipher.getInstance("AES/GCM/NoPadding");
            ci.init(Cipher.ENCRYPT_MODE, key());
            byte[] iv = ci.getIV(), enc = ci.doFinal(d.toString().getBytes(StandardCharsets.UTF_8));
            byte[] all = Arrays.copyOf(iv, iv.length + enc.length);
            System.arraycopy(enc, 0, all, iv.length, enc.length);
            File tmp = new File(c.getFilesDir(), target.getName() + ".tmp");
            Files.write(tmp.toPath(), all);
            if (!tmp.renameTo(target)) throw new IllegalStateException("falha ao gravar");
        } catch (Exception e) {
            throw new RuntimeException("Não foi possível salvar os dados", e);
        }
    }

    /** Uma única vez: inclui Neon e PicPay, sem saldo, se ainda não existirem. */
    static boolean migrate(JSONObject d) throws JSONException {
        JSONObject cfg = d.getJSONObject("cfg");
        if (cfg.optBoolean("v12")) return false;
        String[][] add = {{"Neon", "#00A8E8"}, {"PicPay", "#22C55E"}};
        JSONArray banks = d.getJSONArray("banks");
        for (String[] a : add) {
            boolean exists = false;
            for (int i = 0; i < banks.length(); i++)
                exists |= banks.getJSONObject(i).optString("nome").toLowerCase(java.util.Locale.ROOT).contains(a[0].toLowerCase(java.util.Locale.ROOT));
            if (!exists) bank(d, a[0], "Pagamento", a[1]);
        }
        cfg.put("v12", true);
        return true;
    }

    static boolean migrateBills(JSONObject d) throws JSONException {
        boolean changed = false;
        JSONArray cards = d.getJSONArray("cards");
        for (int i = 0; i < cards.length(); i++) changed |= Fatura.migrate(cards.getJSONObject(i));
        return changed;
    }

    static String id() { return UUID.randomUUID().toString().substring(0, 8); }

    static JSONObject empty() throws JSONException {
        return new JSONObject().put("banks", new JSONArray()).put("cards", new JSONArray()).put("boxes", new JSONArray())
                .put("history", new JSONArray()).put("favs", new JSONArray())
                .put("cfg", new JSONObject().put("lock", true).put("min", 0).put("v12", true));
    }

    /** Cadastro inicial: saldos ficam em branco (sem a chave "saldo"). */
    private static JSONObject seed() throws JSONException {
        JSONObject d = empty();
        d.getJSONObject("cfg").remove("v12"); // deixa migrate() incluir Neon e PicPay
        String mp = bank(d, "Mercado Pago", "Pagamento", "#00A8E8");
        String rv = bank(d, "Revolut Standard", "Multimoeda", "#7C3AED");
        String c6 = bank(d, "C6 Bank", "Corrente", "#9CA3AF");
        d.getJSONArray("boxes")
                .put(new JSONObject().put("id", id()).put("bank", mp).put("nome", "Cofrinho Mercado Pago (CDB)").put("fgc", true))
                .put(new JSONObject().put("id", id()).put("bank", rv).put("nome", "Conta remunerada Revolut").put("cdi", 100).put("fgc", false));
        d.getJSONArray("cards")
                .put(card(rv, "Revolut crédito (limite garantido)", 0).put("venc", 10))
                .put(card(c6, "C6", 93000));
        return d;
    }

    private static String bank(JSONObject d, String nome, String tipo, String cor) throws JSONException {
        String id = id();
        d.getJSONArray("banks").put(new JSONObject().put("id", id).put("nome", nome).put("tipo", tipo).put("moeda", "BRL").put("cor", cor));
        return id;
    }

    private static JSONObject card(String bank, String nome, long limit) throws JSONException {
        return new JSONObject().put("id", id()).put("bank", bank).put("nome", nome).put("tipo", "Crédito").put("limite", limit);
    }
}
