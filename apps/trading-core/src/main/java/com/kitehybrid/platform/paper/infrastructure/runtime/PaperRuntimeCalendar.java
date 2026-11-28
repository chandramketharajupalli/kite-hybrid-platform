package com.kitehybrid.platform.paper.infrastructure.runtime;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.kitehybrid.platform.historical.domain.TradingCalendar;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.HexFormat;

/** Owner-supplied, hash-bound local calendar evidence only; never downloads or guesses a session. */
public final class PaperRuntimeCalendar{
    private PaperRuntimeCalendar(){}
    public static TradingCalendar load(PaperRuntimeProperties properties){
        try{
            var path=Path.of(properties.calendarPath());
            if(!path.isAbsolute()||!Files.isRegularFile(path)||Files.size(path)>262144)throw new IllegalArgumentException();
            var bytes=Files.readAllBytes(path);
            if(bytes.length>262144||!HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)).equalsIgnoreCase(properties.calendarSha256()))throw new IllegalArgumentException();
            return JsonMapper.builder().addModule(new JavaTimeModule()).build().readValue(bytes,TradingCalendar.class);
        }catch(Exception rejected){throw new IllegalArgumentException("Hash-bound local paper calendar required");}
    }
}
