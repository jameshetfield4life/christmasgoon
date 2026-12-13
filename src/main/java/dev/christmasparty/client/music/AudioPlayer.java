package dev.christmasparty.client.music;

import dev.christmasparty.ChristmasParty;
import javazoom.jl.decoder.Bitstream;
import javazoom.jl.decoder.Decoder;
import javazoom.jl.decoder.Header;
import javazoom.jl.decoder.SampleBuffer;
import net.minecraft.client.sound.OggAudioStream;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.SourceDataLine;
import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;

/** Bellekteki MP3/OGG baytlarini ayri bir thread'de cozup javax.sound ile calar. Yazilim ses seviyesi uygulanir. */
final class AudioPlayer {
    private volatile Run current;
    volatile long endedId;
    volatile long failedId;

    void start(long trackId, byte[] data, String fmt, long startMs) {
        stop();
        Run r = new Run(trackId, data, fmt, startMs);
        current = r;
        Thread t = new Thread(r, "christmasparty-audio");
        t.setDaemon(true);
        t.start();
    }

    void stop() {
        Run r = current;
        current = null;
        if (r != null) {
            r.cancel();
        }
    }

    boolean running() {
        Run r = current;
        return r != null && r.alive;
    }

    long trackId() {
        Run r = current;
        return r == null ? 0 : r.trackId;
    }

    long positionMs() {
        Run r = current;
        if (r == null) return 0;
        SourceDataLine l = r.line;
        return r.startMs + (l == null ? 0 : l.getMicrosecondPosition() / 1000L);
    }

    private final class Run implements Runnable {
        final long trackId;
        final byte[] data;
        final String fmt;
        final long startMs;
        volatile boolean cancelled;
        volatile boolean alive = true;
        volatile SourceDataLine line;

        Run(long trackId, byte[] data, String fmt, long startMs) {
            this.trackId = trackId;
            this.data = data;
            this.fmt = fmt;
            this.startMs = startMs;
        }

        void cancel() {
            cancelled = true;
            SourceDataLine l = line;
            if (l != null) {
                try {
                    l.stop();
                    l.flush();
                    l.close();
                } catch (RuntimeException ignored) {
                }
            }
        }

        @Override
        public void run() {
            try {
                if (fmt.equals("ogg")) {
                    playOgg();
                } else {
                    playMp3();
                }
                SourceDataLine l = line;
                if (l != null && !cancelled) {
                    l.drain();
                }
                if (!cancelled) {
                    endedId = trackId;
                }
            } catch (Throwable t) {
                if (!cancelled) {
                    failedId = trackId;
                    ChristmasParty.LOGGER.error("Müzik çalınamadı", t);
                }
            } finally {
                alive = false;
                SourceDataLine l = line;
                if (l != null) {
                    try {
                        l.close();
                    } catch (RuntimeException ignored) {
                    }
                }
            }
        }

        private void open(AudioFormat f) throws Exception {
            DataLine.Info info = new DataLine.Info(SourceDataLine.class, f);
            SourceDataLine l = (SourceDataLine) AudioSystem.getLine(info);
            int buffer = (int) (f.getFrameSize() * f.getSampleRate() / 4);
            l.open(f, buffer - buffer % f.getFrameSize());
            l.start();
            line = l;
            if (cancelled) {
                l.close();
            }
        }

        private void playOgg() throws Exception {
            try (OggAudioStream s = new OggAudioStream(new ByteArrayInputStream(data))) {
                AudioFormat f = s.getFormat();
                open(f);
                long skip = (long) (startMs / 1000.0 * f.getSampleRate()) * f.getFrameSize();
                int frame = f.getFrameSize();
                while (!cancelled) {
                    ByteBuffer bb = s.getBuffer(8192);
                    if (bb == null || !bb.hasRemaining()) break;
                    byte[] buf = new byte[bb.remaining()];
                    bb.get(buf);
                    int off = 0;
                    if (skip > 0) {
                        long drop = Math.min(skip, buf.length);
                        drop -= drop % frame;
                        if (drop == 0 && skip < frame) {
                            skip = 0;
                        } else {
                            skip -= drop;
                            off = (int) drop;
                        }
                        if (off >= buf.length) continue;
                    }
                    int len = buf.length - off;
                    len -= len % frame;
                    if (len <= 0) continue;
                    byte[] out = new byte[len];
                    System.arraycopy(buf, off, out, 0, len);
                    applyGain(out, len);
                    line.write(out, 0, len);
                }
            }
        }

        private void playMp3() throws Exception {
            Bitstream bs = new Bitstream(new ByteArrayInputStream(data));
            Decoder dec = new Decoder();
            double skipMs = startMs;
            Header h;
            while (skipMs > 0 && !cancelled && (h = bs.readFrame()) != null) {
                skipMs -= h.ms_per_frame();
                bs.closeFrame();
            }
            while (!cancelled && (h = bs.readFrame()) != null) {
                SampleBuffer sb = (SampleBuffer) dec.decodeFrame(h, bs);
                if (line == null) {
                    open(new AudioFormat(dec.getOutputFrequency(), 16, dec.getOutputChannels(), true, false));
                    if (cancelled) return;
                }
                short[] pcm = sb.getBuffer();
                int n = sb.getBufferLength();
                byte[] out = new byte[n * 2];
                for (int i = 0; i < n; i++) {
                    out[i * 2] = (byte) pcm[i];
                    out[i * 2 + 1] = (byte) (pcm[i] >> 8);
                }
                applyGain(out, out.length);
                line.write(out, 0, out.length);
                bs.closeFrame();
            }
            bs.close();
        }

        private void applyGain(byte[] b, int len) {
            float g = ClientMusic.gain();
            if (g >= 0.999f) return;
            for (int i = 0; i + 1 < len; i += 2) {
                int s = (short) ((b[i] & 0xFF) | (b[i + 1] << 8));
                s = Math.round(s * g);
                b[i] = (byte) s;
                b[i + 1] = (byte) (s >> 8);
            }
        }
    }
}
