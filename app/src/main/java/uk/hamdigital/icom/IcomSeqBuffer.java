package uk.hamdigital.icom;
/**
 * Caches Icom command packets by sequence number.
 * @author BGY70Z
 * @date 2023-03-20
 */

import java.util.ArrayList;

public class IcomSeqBuffer {
    private long last=System.currentTimeMillis();

    public static class SeqBufEntry {
        public short seq; // Packet sequence number.
        public byte[] data; // Command bytes.
        public long addedAt; // Insertion time in milliseconds. Entries expire after 10 seconds.

        public SeqBufEntry(short seq, byte[] data) {
            this.seq = seq;
            this.data = data;
            addedAt = System.currentTimeMillis();
        }
    }

    public ArrayList<SeqBufEntry> entries = new ArrayList<>();

    /**
     * Adds a command to the cache.
     *
     * @param seq the packet sequence number
     * @param data the command bytes
     */
    public synchronized void add(short seq, byte[] data) {
        entries.add(new SeqBufEntry(seq, data));
        last=System.currentTimeMillis();
        purgeOldEntries();
    }

    /**
     * Removes commands older than the retention period.
     */
    public void purgeOldEntries() {
        if (entries.size() == 0) return;
        long now=System.currentTimeMillis();
        for (int i = entries.size()-1; i >=0 ; i--) { // Iterate backwards so removals do not shift unvisited entries.
            if (now-entries.get(i).addedAt>IComPacketTypes.PURGE_MILLISECONDS){
                entries.remove(i);
            }
        }

    }

    /**
     * Looks up a cached command by sequence number.
     *
     * @param seqNum the packet sequence number
     * @return the command bytes or {@code null} if the packet is not cached
     */
    public synchronized byte[] get(int seqNum) {
        int founded = -1;
        for (int i = entries.size() - 1; i >= 0; i--) {
            if (entries.get(i).seq == seqNum) {
                founded = i;
            }
        }
        if (founded != -1) {
            return entries.get(founded).data;
        } else {
            return null;
        }
    }
    public long getTimeOut(){
        return System.currentTimeMillis()-last;
    }
}
