package com.mafiizz.desvie;

public final class Protocolo {
    public static final int VERSAO = 1, PORTA_TCP = 47800, PORTA_UDP = 47801;
    public static String qr(String ip, String codigo) {
        return "desvie://" + ip + "?tcp=" + PORTA_TCP + "&udp=" + PORTA_UDP + "&c=" + codigo + "&v=" + VERSAO;
    }
}
