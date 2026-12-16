package uk.hamdigital.icom;
/**
 * Icom audio stream with ordered receive playback and PCM transmission.
 * @author BGY70Z
 * @date 2023-08-26
 */

import android.util.Log;


import java.net.DatagramPacket;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadPoolExecutor;

public class IcomAudioUdp extends AudioUdp {
    private static final String TAG = "IcomAudioUdp";


    private volatile boolean oneShotAudioActive;
    private volatile long oneShotAudioPackets;
    private final ExecutorService doTXThreadPool = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "icom-audio-tx-one-shot");
        thread.setDaemon(true);
        return thread;
    });


    @Override
    public void sendTxAudioData(float[] audioData) {
        if (audioData==null) return;

        short[] temp=new short[audioData.length];
        // Convert 12 kHz floating-point samples to signed 16-bit PCM.
        for (int i = 0; i < audioData.length; i++) {
            float x = audioData[i];
            if (x > 1.0)
                x = 1.0f;
            else if (x < -1.0)
                x = -1.0f;
            temp[i] = (short)  (x * 32767.0);
        }
        oneShotAudioPackets = 0;
        oneShotAudioActive = true;
        try { doTXThreadPool.execute(new DoTXAudioRunnable(this, temp)); }
        catch (RuntimeException error) { oneShotAudioActive = false; throw error; }
    }

    public boolean isOneShotActive() { return oneShotAudioActive; }
    public long oneShotPacketCount() { return oneShotAudioPackets; }
    private static class DoTXAudioRunnable implements Runnable{
        IcomAudioUdp icomAudioUdp;
        final short[] audioData;

        public DoTXAudioRunnable(IcomAudioUdp icomAudioUdp, short[] audioData) {
            this.icomAudioUdp = icomAudioUdp;
            this.audioData = audioData;
        }

        @Override
        public void run() {
            if (audioData==null) { icomAudioUdp.oneShotAudioActive = false; return; }
            try {
            final int partialLen = IComPacketTypes.TX_BUFFER_SIZE * 2; // Two bytes per sample.
            // Send little-endian PCM with silence before and after the recording.
            byte[] audioPacket = new byte[partialLen];
            for (int i = 0; i < (audioData.length / IComPacketTypes.TX_BUFFER_SIZE) + 8; i++) {
                if (!icomAudioUdp.isPttOn) break;
                long now = System.currentTimeMillis() - 1;

                icomAudioUdp.sendTrackedPacket(IComPacketTypes.AudioPacket.getTxAudioPacket(audioPacket
                        , (short) 0, icomAudioUdp.localId, icomAudioUdp.remoteId, icomAudioUdp.nextInnerSeq()));
                icomAudioUdp.oneShotAudioPackets++;

                Arrays.fill(audioPacket,(byte)0x00);
                if (i>=3) { // Prepare the next packet after the initial silence.
                    for (int j = 0; j < IComPacketTypes.TX_BUFFER_SIZE; j++) {
                        if ((i-3) * IComPacketTypes.TX_BUFFER_SIZE + j < audioData.length) {
                            System.arraycopy(IComPacketTypes.shortToBigEndian((short)
                                            (audioData[(i-3) * IComPacketTypes.TX_BUFFER_SIZE + j]
                                                    * 1.0f))
                                    , 0, audioPacket, j * 2, 2);
                        }
                    }
                }
                while (icomAudioUdp.isPttOn) {
                    if (System.currentTimeMillis() - now >= 21) { // Pace packets at 20 ms intervals.
                        break;
                    }
                }
            }
            Log.d(TAG, "run: 音频发送完毕！！" );
            } finally {
                icomAudioUdp.oneShotAudioActive = false;
            }
        }

    }


    // ---- HF Digital Modes: streamed transmit audio (FreeDV voice), added to FT8CN's code (ANDROID_CHANGES.txt) ----
    // sendTxAudioData above sends one finished recording (padded with silence, on its own thread); live speech needs a
    // stream instead: pushTxAudio queues 12 kHz samples as they are made, and the stream thread sends a packet of
    // TX_BUFFER_SIZE samples (20 ms) every 20 ms while PTT is on - silence if the queue has run dry.
    private final short[] txFifo = new short[12000 * 2];
    private int txHead = 0, txCount = 0;
    // Hold a short amount of microphone audio before starting the network
    // stream. This covers capture/scheduler jitter and the first radio-side
    // buffer fill, without adding a noticeable conversational delay.
    private static final int TX_PREBUFFER_SAMPLES = 12_000 * 60 / 1000; // 60 ms
    private static final long TX_PRIME_MAX_WAIT_MS = 250L;
    private final java.util.concurrent.atomic.AtomicBoolean streaming = new java.util.concurrent.atomic.AtomicBoolean(false);
    private volatile Thread streamThread;
    private volatile long streamPackets;
    private final java.util.concurrent.atomic.AtomicLong streamGeneration = new java.util.concurrent.atomic.AtomicLong();

    /** Queue 12 kHz transmit samples (the oldest are dropped if the queue is full). */
    public synchronized void pushTxAudio(short[] s, int n) {
        for (int i = 0; i < n; i++) {
            if (txCount == txFifo.length) { txHead = (txHead + 1) % txFifo.length; txCount--; } // (full: drop the oldest)
            txFifo[(txHead + txCount) % txFifo.length] = s[i]; txCount++;
        }
    }

    private synchronized void pullTxAudio(short[] out) {   // the next packet's samples (zeros where the queue is short)
        for (int i = 0; i < out.length; i++) {
            if (txCount > 0) { out[i] = txFifo[txHead]; txHead = (txHead + 1) % txFifo.length; txCount--; } else out[i] = 0;
        }
    }

    public synchronized boolean startTxStream() {
        if (streaming.get()) return false;
        txHead = 0; txCount = 0; streamPackets = 0;
        final long generation = streamGeneration.incrementAndGet();
        streaming.set(true);
        Thread worker = new Thread(() -> {
            short[] samples = new short[IComPacketTypes.TX_BUFFER_SIZE];
            byte[] audioPacket = new byte[IComPacketTypes.TX_BUFFER_SIZE * 2];
            long next = System.currentTimeMillis();
            boolean primed = false;
            long primeStart = System.currentTimeMillis();
            try {
                while (streaming.get() && streamGeneration.get() == generation) {
                    if (!primed) {
                        int queued;
                        synchronized (this) { queued = txCount; }
                        if (queued < TX_PREBUFFER_SAMPLES &&
                                System.currentTimeMillis() - primeStart < TX_PRIME_MAX_WAIT_MS) {
                            try { Thread.sleep(5); } catch (InterruptedException e) { break; }
                            continue;
                        }
                        primed = true;
                        next = System.currentTimeMillis();
                    }
                    pullTxAudio(samples);
                    for (int j = 0; j < samples.length; j++) System.arraycopy(IComPacketTypes.shortToBigEndian(samples[j]), 0, audioPacket, j * 2, 2);
                    sendTrackedPacket(IComPacketTypes.AudioPacket.getTxAudioPacket(audioPacket, (short) 0, localId, remoteId, nextInnerSeq()));
                    streamPackets++;
                    next += 20;
                    long wait = next - System.currentTimeMillis();
                    if (wait > 0) try { Thread.sleep(wait); } catch (InterruptedException e) { break; }
                }
            } catch (Throwable error) {
                Log.e(TAG, "TX audio stream failed", error);
            } finally {
                if (streamGeneration.get() == generation) {
                    streaming.set(false);
                    synchronized (this) { txCount = 0; }
                }
                if (streamThread == Thread.currentThread()) streamThread = null;
            }
        }, "icom-tx-stream");
        streamThread = worker;
        try {
            worker.start();
            return worker.isAlive();
        } catch (Throwable error) {
            streaming.set(false);
            streamThread = null;
            return false;
        }
    }

    public boolean isTxStreaming() { return streaming.get(); }
    public long txStreamPackets() { return streamPackets; }
    public synchronized int txQueued() { return txCount; }

    public void stopTxStream() {
        streaming.set(false);
        streamGeneration.incrementAndGet();
        Thread worker = streamThread;
        if (worker != null) worker.interrupt();
        if (worker != null && worker != Thread.currentThread()) {
            try { worker.join(80); } catch (InterruptedException error) { Thread.currentThread().interrupt(); }
        }
        synchronized (this) { txCount = 0; }
    }

    @Override
    public void stopTXAudio() { stopTxStream(); isPttOn = false; }

    @Override
    public void close() {
        stopTXAudio();
        doTXThreadPool.shutdownNow();
        super.close();
    }

    @Override
    public void onDataReceived(DatagramPacket packet, byte[] data) {
        super.onDataReceived(packet, data);
        // Preserve the negotiated sample rate when forwarding received PCM.
        if (!IComPacketTypes.AudioPacket.isAudioPacket(data)) return;
        byte[] audioData = IComPacketTypes.AudioPacket.getAudioData(data);
        // A receive callback can finish login. Never hold the transmit queue monitor
        // while calling it, as disconnect releases that queue under the session lock.
        synchronized (rxLock) {
            rxInOrder(IComPacketTypes.ControlPacket.getSeq(data) & 0xFFFF, audioData);
        }
    }

    // ---- HF Digital Modes: receive audio in sequence (ANDROID_CHANGES.txt) ----
    // FT8CN passed audio packets on as they arrived. Over WiFi some are lost or come late, and every one lost shifted the
    // timing of all that followed - SSTV pictures broke into bands, each shifted sideways. Now, as wfview does it: the
    // packets are held briefly in sequence order; a missing one is asked for again (a retransmit request, type 0x01 with
    // its sequence number); if it has still not come when its turn is up (RX_HOLD packets later), its 20 ms is filled
    // with silence, so everything after it keeps its time.
    private static final int RX_HOLD = 15;                       // 300 ms: wait longer for a retransmitted mobile packet
    private static final long RX_RETRY_MS = 40L;                 // ask again sooner while the gap is still recoverable
    private final java.util.TreeMap<Integer, byte[]> rxHeld = new java.util.TreeMap<>(); // waiting, by distance from rxNext
    private final java.util.HashMap<Integer, Long> rxAsked = new java.util.HashMap<>(); // sequence -> last retransmit request
    private int rxNext = -1;                                     // the sequence number due next (-1: not yet known)
    private int rxLastLen = 0;                                   // a packet's audio bytes (for a silent one)
    public volatile long rxPackets, rxLost, rxRecovered, rxLate;  // counts: received, filled with silence, recovered by asking, too late (dropped)
    public volatile long lastAudioPacketMs;                       // wall-clock freshness for the receive/transmit audio path

    private final Object rxLock = new Object();

    private void rxInOrder(int seq, byte[] audio) {
        rxPackets++; rxLastLen = audio.length; lastAudioPacketMs = System.currentTimeMillis();
        if (rxNext < 0) rxNext = seq;
        int d = (seq - rxNext) & 0xFFFF;                         // how far ahead of the one due
        if (d >= 0x8000) { rxLate++; return; }                   // behind: already played (or filled) - dropped
        if (d > 200) { rxFlush(); rxNext = seq; d = 0; }         // a big jump (the stream restarted): start again from here
        if (rxAsked.remove(seq) != null) rxRecovered++;
        rxHeld.put(d, audio);
        rxRelease();
    }

    private void rxRelease() {                                   // (under the lock) play what is in order; ask for / fill gaps
        while (!rxHeld.isEmpty()) {
            byte[] next = rxHeld.remove(0);
            if (next == null) {                                  // the one due is missing
                int newest = rxHeld.lastKey();
                long now = System.currentTimeMillis();
                for (int k = 0; k < newest; k++) {               // ask again every 80 ms on mobile links
                    int s = (rxNext + k) & 0xFFFF;
                    if (!rxHeld.containsKey(k)) {
                        Long askedAt = rxAsked.get(s);
                        if (askedAt == null || now - askedAt >= RX_RETRY_MS) {
                            sendUntrackedPacket(IComPacketTypes.ControlPacket.toBytes(IComPacketTypes.CMD_RETRANSMIT, (short) s, localId, remoteId));
                            rxAsked.put(s, now);
                        }
                    }
                }
                if (newest < RX_HOLD) return;                    // wait for it a little
                next = new byte[rxLastLen]; rxLost++;            // too long: its time in silence
                rxAsked.remove(rxNext);
            }
            if (onStreamEvents != null) onStreamEvents.OnReceivedAudioData(rxNext, next);
            rxNext = (rxNext + 1) & 0xFFFF;                      // the next one is due: shift the waiting ones down
            java.util.TreeMap<Integer, byte[]> moved = new java.util.TreeMap<>();
            for (java.util.Map.Entry<Integer, byte[]> e : rxHeld.entrySet()) moved.put(e.getKey() - 1, e.getValue());
            rxHeld.clear(); rxHeld.putAll(moved);
        }
    }

    private void rxFlush() {                                     // (under the lock) play all that is held, in order
        for (java.util.Map.Entry<Integer, byte[]> e : rxHeld.entrySet()) {
            if (onStreamEvents != null) onStreamEvents.OnReceivedAudioData((rxNext + e.getKey()) & 0xFFFF, e.getValue());
        }
        rxHeld.clear(); rxAsked.clear();
    }
}
