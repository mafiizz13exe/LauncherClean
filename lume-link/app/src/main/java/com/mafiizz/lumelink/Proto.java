package com.mafiizz.lumelink;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/** Protocolo TV <-> celular: [int tamanho][byte tipo][dados]. */
final class Proto {
    static final byte HELLO = 1, HELLO_OK = 2, HELLO_FAIL = 3;
    static final byte APPS = 0x10, LAUNCH = 0x11, STOP = 0x12;
    static final byte FRAME = 0x20;
    static final byte AUDIO = 0x21; // PCM 16 bits, estéreo, 48000 Hz
    static final byte TOUCH = 0x30, KEY = 0x31;
    static final byte PING = 0x40;

    static final int KEY_BACK = 1, KEY_HOME = 2, KEY_RECENTS = 3, KEY_NOTIF = 4;
    static final int TOUCH_TAP = 0, TOUCH_SWIPE = 1;

    private static final int MAX = 8 * 1024 * 1024;

    static final class Msg {
        byte type;
        byte[] data;
    }

    static void write(DataOutputStream out, byte type, byte[] payload) throws IOException {
        synchronized (out) {
            out.writeInt(payload.length + 1);
            out.writeByte(type);
            out.write(payload);
            out.flush();
        }
    }

    static Msg read(DataInputStream in) throws IOException {
        int len = in.readInt();
        if (len < 1 || len > MAX) throw new IOException("quadro inválido");
        Msg m = new Msg();
        m.type = in.readByte();
        m.data = new byte[len - 1];
        in.readFully(m.data);
        return m;
    }
}
