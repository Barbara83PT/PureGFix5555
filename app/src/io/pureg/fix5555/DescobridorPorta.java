package io.pureg.fix5555;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.util.Log;

import java.io.DataInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Descobre a porta local onde o {@code adbd} da Depuração sem fios ({@code _adb-tls-connect._tcp}) está à escuta.
 * Tenta primeiro por mDNS ({@link NsdManager}) e recorre a varrimento em {@code 127.0.0.1} se o mDNS não responder.
 */
final class DescobridorPorta {
    private static final String TAG = "PureGFix5555";
    private static final String TIPO_SERVICO = "_adb-tls-connect._tcp.";
    private static final int PORTA_INICIAL = 30000;
    private static final int PORTA_FINAL = 50999;

    private DescobridorPorta() {}

    static int procurar(Context context) {
        int viaMdns = procurarViaMdns(context, 5000);
        if (viaMdns > 0) {
            Log.i(TAG, "Porta TLS encontrada via mDNS: " + viaMdns);
            return viaMdns;
        }
        Log.i(TAG, "mDNS sem resposta; a procurar porta TLS em 127.0.0.1...");
        int viaScan = procurarViaLoopback();
        if (viaScan > 0) {
            Log.i(TAG, "Porta TLS encontrada por varrimento local: " + viaScan);
        }
        return viaScan;
    }

    /**
     * Testa se {@code host:porta} aceita TCP e responde a um pacote {@code CNXN} com o comando {@code STLS}.
     */
    static boolean portaFalaStls(String host, int porta, int timeoutMs) {
        return primeiroComandoAdb(host, porta, timeoutMs) == AdbLigacao.STLS;
    }

    /**
     * Envia {@code CNXN} e devolve o código do primeiro comando devolvido pelo {@code adbd} (ou 0 se falhar).
     */
    static int primeiroComandoAdb(String host, int porta, int timeoutMs) {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(host, porta), timeoutMs);
            s.setSoTimeout(timeoutMs);
            byte[] payload = "host::\0".getBytes(StandardCharsets.US_ASCII);
            int soma = 0;
            for (byte x : payload) soma += x & 0xff;
            ByteBuffer env = ByteBuffer.allocate(24 + payload.length).order(ByteOrder.LITTLE_ENDIAN);
            env.putInt(AdbLigacao.CNXN);
            env.putInt(0x01000001);
            env.putInt(256 * 1024);
            env.putInt(payload.length);
            env.putInt(soma);
            env.putInt(AdbLigacao.CNXN ^ 0xffffffff);
            env.put(payload);
            s.getOutputStream().write(env.array());
            s.getOutputStream().flush();

            byte[] resp = new byte[24];
            new DataInputStream(s.getInputStream()).readFully(resp);
            ByteBuffer r = ByteBuffer.wrap(resp).order(ByteOrder.LITTLE_ENDIAN);
            int comando = r.getInt();
            r.getInt(); r.getInt(); r.getInt(); r.getInt();
            int magia = r.getInt();
            if ((comando ^ 0xffffffff) != magia) return 0;
            return comando;
        } catch (IOException ignored) {
            return 0;
        } finally {
            try { s.close(); } catch (IOException ignored) {}
        }
    }

    private static int procurarViaMdns(Context context, long timeoutMs) {
        NsdManager nsd = (NsdManager) context.getSystemService(Context.NSD_SERVICE);
        if (nsd == null) return 0;

        WifiManager.MulticastLock lock = null;
        try {
            WifiManager wifi = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wifi != null) {
                lock = wifi.createMulticastLock("PureGFix5555-mDNS");
                lock.setReferenceCounted(false);
                lock.acquire();
            }
        } catch (Exception ignored) {}

        BlockingQueue<NsdServiceInfo> fila = new LinkedBlockingQueue<>();
        AtomicInteger portaEncontrada = new AtomicInteger(0);
        CountDownLatch descobertaIniciada = new CountDownLatch(1);

        NsdManager.DiscoveryListener listener = new NsdManager.DiscoveryListener() {
            @Override public void onStartDiscoveryFailed(String serviceType, int errorCode) {
                descobertaIniciada.countDown();
            }
            @Override public void onStopDiscoveryFailed(String serviceType, int errorCode) {}
            @Override public void onDiscoveryStarted(String serviceType) {
                descobertaIniciada.countDown();
            }
            @Override public void onDiscoveryStopped(String serviceType) {}
            @Override public void onServiceFound(NsdServiceInfo serviceInfo) {
                fila.offer(serviceInfo);
            }
            @Override public void onServiceLost(NsdServiceInfo serviceInfo) {}
        };

        try {
            nsd.discoverServices(TIPO_SERVICO, NsdManager.PROTOCOL_DNS_SD, listener);
            long prazo = System.currentTimeMillis() + timeoutMs;
            while (portaEncontrada.get() == 0 && System.currentTimeMillis() < prazo) {
                long restante = prazo - System.currentTimeMillis();
                if (restante <= 0) break;
                NsdServiceInfo candidato = fila.poll(Math.min(restante, 400), TimeUnit.MILLISECONDS);
                if (candidato == null) continue;
                int porta = resolverETestar(nsd, candidato, Math.min(1500, prazo - System.currentTimeMillis()));
                if (porta > 0) {
                    portaEncontrada.set(porta);
                    break;
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Erro na descoberta mDNS: " + e.getMessage());
        } finally {
            try { nsd.stopServiceDiscovery(listener); } catch (Exception ignored) {}
            if (lock != null && lock.isHeld()) {
                try { lock.release(); } catch (Exception ignored) {}
            }
        }
        return portaEncontrada.get();
    }

    private static int resolverETestar(NsdManager nsd, NsdServiceInfo candidato, long timeoutMs) {
        if (timeoutMs <= 0) return 0;
        AtomicInteger porta = new AtomicInteger(0);
        CountDownLatch concluido = new CountDownLatch(1);
        try {
            nsd.resolveService(candidato, new NsdManager.ResolveListener() {
                @Override public void onResolveFailed(NsdServiceInfo serviceInfo, int errorCode) {
                    concluido.countDown();
                }
                @Override public void onServiceResolved(NsdServiceInfo serviceInfo) {
                    int p = serviceInfo.getPort();
                    if (p > 0) porta.set(p);
                    concluido.countDown();
                }
            });
            concluido.await(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (Exception ignored) {}

        int p = porta.get();
        if (p > 0 && portaFalaStls("127.0.0.1", p, 600)) {
            return p;
        }
        return 0;
    }

    private static int procurarViaLoopback() {
        AtomicInteger encontrada = new AtomicInteger(0);
        int threads = 24;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        int total = PORTA_FINAL - PORTA_INICIAL + 1;
        int bloco = (total + threads - 1) / threads;

        for (int t = 0; t < threads; t++) {
            final int inicio = PORTA_INICIAL + t * bloco;
            final int fim = Math.min(PORTA_FINAL, inicio + bloco - 1);
            pool.execute(() -> {
                for (int p = inicio; p <= fim && encontrada.get() == 0 && !Thread.currentThread().isInterrupted(); p++) {
                    if (portaFalaStls("127.0.0.1", p, 400)) {
                        encontrada.compareAndSet(0, p);
                        return;
                    }
                }
            });
        }

        pool.shutdown();
        try {
            long prazo = System.currentTimeMillis() + 12_000;
            while (!pool.isTerminated() && encontrada.get() == 0 && System.currentTimeMillis() < prazo) {
                pool.awaitTermination(150, TimeUnit.MILLISECONDS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            pool.shutdownNow();
        }
        return encontrada.get();
    }
}
