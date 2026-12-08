package com.mafiizz.painelvolume;

import android.content.pm.PackageManager;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;

import rikka.shizuku.Shizuku;

/** Roda comandos de shell pelo Shizuku (para liberar a configuração restrita e a permissão segura). */
final class ShizukuHelper {
    private ShizukuHelper() {}

    static boolean running() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean granted() {
        try {
            return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    static void requestPermission() {
        try {
            Shizuku.requestPermission(4242);
        } catch (Throwable ignored) {
        }
    }

    /** Executa um comando de shell com a identidade do Shizuku e devolve a saída. */
    static String exec(String cmd) throws Exception {
        Method m = Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
        m.setAccessible(true);
        Process p = (Process) m.invoke(null, new Object[]{new String[]{"sh", "-c", cmd}, null, null});
        StringBuilder sb = new StringBuilder();
        BufferedReader out = new BufferedReader(new InputStreamReader(p.getInputStream()));
        BufferedReader err = new BufferedReader(new InputStreamReader(p.getErrorStream()));
        String line;
        while ((line = out.readLine()) != null) sb.append(line).append('\n');
        while ((line = err.readLine()) != null) sb.append(line).append('\n');
        p.waitFor();
        return sb.toString().trim();
    }
}
