package com.kitehybrid.platform.paper.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.kitehybrid.platform.paper.application.PaperJournalCommand;
import com.kitehybrid.platform.paper.application.PaperJournalEntry;
import com.kitehybrid.platform.paper.domain.PaperAccount;
import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Internal versioned storage encoding, separate from domain types and transport contracts. */
final class PaperPersistenceCodec {
    private final ObjectMapper mapper = JsonMapper.builder().addModule(new JavaTimeModule()).addModule(new Jdk8Module()).build();
    record StoredEvent(String encoding, String version, PaperAccount.Id accountId, long sequence,
            String previousHash, String beforeStateHash, String afterStateHash, String operation,
            String command, Instant recordedAt, String hash) { }

    String write(Object value) {
        try { return mapper.writeValueAsString(value); }
        catch (JsonProcessingException failure) { throw new IllegalStateException("PAPER_STORAGE_ENCODING_FAILURE", failure); }
    }
    <T> T read(String json, Class<T> type) {
        try { return mapper.readValue(json, type); }
        catch (JsonProcessingException failure) { throw new IllegalStateException("PAPER_STORAGE_DECODING_FAILURE", failure); }
    }
    String hash(Object value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(write(value).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
    String event(PaperJournalEntry entry) {
        entry.verify();
        return write(new StoredEvent("PaperStorage.v1", entry.version(), entry.accountId(), entry.sequence(),
                entry.previousHash(), entry.beforeStateHash(), entry.afterStateHash(), entry.command().operation().name(),
                write(entry.command()), entry.recordedAt(), entry.hash()));
    }
    PaperJournalEntry event(String json) {
        var value = read(json, StoredEvent.class);
        if (!"PaperStorage.v1".equals(value.encoding())) throw new IllegalStateException("PAPER_STORAGE_VERSION");
        PaperJournalCommand command = switch (value.operation()) {
            case "RESERVE" -> read(value.command(), PaperJournalCommand.Reserve.class);
            case "RECORD_FILL" -> read(value.command(), PaperJournalCommand.Fill.class);
            case "CANCEL_RESERVATION" -> read(value.command(), PaperJournalCommand.Cancel.class);
            default -> throw new IllegalStateException("PAPER_STORAGE_COMMAND_VERSION");
        };
        var entry = new PaperJournalEntry(value.version(), value.accountId(), value.sequence(), value.previousHash(),
                value.beforeStateHash(), value.afterStateHash(), command, value.recordedAt(), value.hash());
        entry.verify(); return entry;
    }
}
