package com.spotui.bridge;

import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Local TCP PCM Relay Server (default 127.0.0.1:8766) for SpotUI Live Game Translator.
 * Streams 16 kHz / 16-bit little-endian mono PCM captured from external teammate voice
 * / game playback directly into SpotUI without requiring root or MediaProjection dialogs.
 */
final class BridgeTranslatorRelay {

    interface Logger {
        void log(String category, String message);
    }

    private final Logger logger;
    private final AtomicBoolean serverRunning = new AtomicBoolean(false);
    private final List<ClientSession> clients = new CopyOnWriteArrayList<>();

    private ServerSocket serverSocket;
    private Thread acceptThread;
    private volatile int port = 8766;
    private volatile float liveTranslatorRms = 0f;

    private static final class ClientSession {
        final Socket socket;
        final OutputStream out;
        final Object writeLock = new Object();
        volatile boolean alive = true;

        ClientSession(Socket socket) throws Exception {
            this.socket = socket;
            this.socket.setTcpNoDelay(true);
            this.socket.setSoTimeout(2500);
            this.out = socket.getOutputStream();
        }

        void closeQuietly() {
            alive = false;
            try { socket.close(); } catch (Throwable ignored) {}
        }
    }

    BridgeTranslatorRelay(Logger logger) {
        this.logger = logger;
    }

    synchronized void start(int listenPort) {
        int clamped = Math.max(1024, Math.min(65535, listenPort));
        if (serverRunning.get() && port == clamped) {
            return;
        }
        stop();
        this.port = clamped;
        this.serverRunning.set(true);
        acceptThread = new Thread(this::acceptLoop, "BridgeTranslatorRelay");
        acceptThread.setDaemon(true);
        acceptThread.start();
    }

    synchronized void stop() {
        serverRunning.set(false);
        liveTranslatorRms = 0f;
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (Throwable ignored) {
        }
        serverSocket = null;
        for (ClientSession c : clients) {
            c.closeQuietly();
        }
        clients.clear();
        if (acceptThread != null && acceptThread != Thread.currentThread()) {
            acceptThread.interrupt();
        }
        acceptThread = null;
    }

    boolean isServerActive() {
        return serverRunning.get();
    }

    int getPort() {
        return port;
    }

    int getClientCount() {
        return clients.size();
    }

    boolean hasClients() {
        return !clients.isEmpty();
    }

    float getLiveRms() {
        return liveTranslatorRms;
    }

    /**
     * Downsamples an arbitrary PCM 16-bit interleaved frame buffer to 16 kHz mono little-endian bytes
     * and broadcasts non-blockingly to connected SpotUI Translator clients.
     */
    void publishAudioFrame(short[] pcm, int sampleCount, int srcSampleRate, int srcChannels) {
        if (!serverRunning.get() || pcm == null || sampleCount <= 0 || srcSampleRate <= 0 || srcChannels <= 0) {
            return;
        }
        int totalFrames = sampleCount / srcChannels;
        if (totalFrames <= 0) return;

        // Compute RMS of incoming frame even if zero clients so telemetry reflects teammate audio presence
        long sumSq = 0L;
        for (int f = 0; f < totalFrames; f++) {
            int mono;
            if (srcChannels >= 2) {
                mono = (pcm[f * srcChannels] + pcm[f * srcChannels + 1]) >> 1;
            } else {
                mono = pcm[f];
            }
            sumSq += (long) mono * (long) mono;
        }
        liveTranslatorRms = (float) Math.min(1.0, Math.sqrt((double) sumSq / totalFrames) / 16000.0);

        if (clients.isEmpty()) return;

        final int outRate = 16000;
        int outFrames = (int) Math.max(1L, ((long) totalFrames * outRate) / srcSampleRate);
        byte[] payload = new byte[outFrames * 2];

        double step = (double) totalFrames / outFrames;
        for (int i = 0; i < outFrames; i++) {
            int srcIdx = Math.min(totalFrames - 1, (int) Math.floor(i * step));
            short s;
            if (srcChannels >= 2) {
                s = (short) ((pcm[srcIdx * srcChannels] + pcm[srcIdx * srcChannels + 1]) >> 1);
            } else {
                s = pcm[srcIdx];
            }
            payload[i * 2] = (byte) (s & 0xFF);
            payload[i * 2 + 1] = (byte) ((s >>> 8) & 0xFF);
        }

        for (ClientSession session : clients) {
            if (!session.alive) {
                clients.remove(session);
                continue;
            }
            try {
                synchronized (session.writeLock) {
                    session.out.write(payload);
                    session.out.flush();
                }
            } catch (Throwable t) {
                session.closeQuietly();
                clients.remove(session);
                if (logger != null) {
                    logger.log("IPC", "Translator PCM relay client disconnected (" + clients.size() + " remaining)");
                }
            }
        }
    }

    private void acceptLoop() {
        try (ServerSocket ss = new ServerSocket()) {
            serverSocket = ss;
            ss.setReuseAddress(true);
            ss.bind(new java.net.InetSocketAddress(InetAddress.getByName("127.0.0.1"), port));
            if (logger != null) {
                logger.log("IPC", "Translator PCM relay listening on 127.0.0.1:" + port + " (16kHz mono s16le)");
            }
            while (serverRunning.get()) {
                Socket sock = ss.accept();
                if (!serverRunning.get()) {
                    try { sock.close(); } catch (Throwable ignored) {}
                    break;
                }
                try {
                    ClientSession session = new ClientSession(sock);
                    clients.add(session);
                    if (logger != null) {
                        logger.log("IPC", "Translator client connected on :" + port + " (active=" + clients.size() + ")");
                    }
                } catch (Throwable t) {
                    try { sock.close(); } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable t) {
            if (serverRunning.get() && logger != null) {
                logger.log("WARN", "Translator relay stopped on :" + port + " (" + t.getMessage() + ")");
            }
        } finally {
            serverRunning.set(false);
        }
    }
}
