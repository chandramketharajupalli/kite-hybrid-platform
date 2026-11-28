package com.kitehybrid.platform.paper.application;

import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;

/** The exact preserved research CSV, with synthetic identities that cannot be broker tokens. */
public final class PaperSignalUniverse {
    private final Map<InstrumentId,String> members;
    private PaperSignalUniverse(Map<InstrumentId,String> members) { this.members=Map.copyOf(members); }
    public static PaperSignalUniverse fromCsvBytes(byte[] csv) {
        Objects.requireNonNull(csv);
        try {
            String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(csv));
            if(!PaperSignalQualification.UNIVERSE.equals(hash)) throw new IllegalArgumentException("Frozen universe bytes required");
        } catch(NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
        var lines=new String(csv,StandardCharsets.UTF_8).lines().toList();
        if(lines.size()!=1116 || !lines.getFirst().equals("symbol,exchange,enabled")) throw new IllegalArgumentException("Canonical universe required");
        var members=new HashMap<InstrumentId,String>();
        for(var line:lines.subList(1,lines.size())) {
            var cells=line.split(",",-1);
            if(cells.length!=3 || cells[0].isBlank() || !cells[1].equals("NSE") || !cells[2].equals("TRUE")
                    || members.putIfAbsent(syntheticInstrument(cells[0]),cells[0])!=null)
                throw new IllegalArgumentException("Invalid frozen universe member");
        }
        return new PaperSignalUniverse(members);
    }
    public Map<InstrumentId,String> members() { return members; }
    public static InstrumentId syntheticInstrument(String symbol) {
        return new InstrumentId(UUID.nameUUIDFromBytes(("SYNTHETIC_ONLY:NSE:"+Objects.requireNonNull(symbol)).getBytes(StandardCharsets.UTF_8)));
    }
}
