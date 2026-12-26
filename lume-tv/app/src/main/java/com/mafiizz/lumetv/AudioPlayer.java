package com.mafiizz.lumetv;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.SystemClock;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Toca o som do celular (PCM) na TV, com atraso ajustável para casar com a imagem. */
final class AudioPlayer {
    static final AudioPlayer I = new AudioPlayer();
    static final int RATE = 48000;

    private static final class Chunk {
        final long t;
        final byte[] d;
        Chunk(long t, byte[] d) { this.t = t; this.d = d; }
    }

    private final LinkedBlockingQueue<Chunk> q = new LinkedBlockingQueue<>();
    volatile int delayMs = 200;
    private AudioTrack track;
    private Thread th;

    synchronized void push(byte[] d) {
        ensure();
        if (q.size() > 250) q.clear();
        q.offer(new Chunk(SystemClock.uptimeMillis(), d));
    }

    private void ensure() {
        if (th != null) return;
        int min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
        final AudioTrack tr = new AudioTrack(AudioManager.STREAM_MUSIC, RATE, AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT, Math.max(min * 3, 19200), AudioTrack.MODE_STREAM);
        tr.play();
        track = tr;
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                while (th == Thread.currentThread()) {
                    try {
                        Chunk c = q.poll(500, TimeUnit.MILLISECONDS);
                        if (c == null) continue;
                        long wait = c.t + delayMs - SystemClock.uptimeMillis();
                        if (wait > 0) Thread.sleep(wait);
                        tr.write(c.d, 0, c.d.length);
                    } catch (InterruptedException e) {
                        return;
                    } catch (Exception e) {
                        return;
                    }
                }
            }
        }, "lume-audio");
        t.setDaemon(true);
        th = t;
        t.start();
    }

    synchronized void reset() {
        Thread t = th;
        th = null;
        q.clear();
        if (t != null) t.interrupt();
        if (track != null) {
            try { track.pause(); track.flush(); track.release(); } catch (Exception ignored) { }
            track = null;
        }
    }
}
