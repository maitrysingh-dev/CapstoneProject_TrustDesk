package com.trustdesk.util;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/** Thin wrapper over the application's ObjectMapper for the JSON columns stored in the database. */
@Component
public class Json {
    private final ObjectMapper mapper;
    private final ObjectMapper canonical;

    public Json(ObjectMapper mapper) {
        this.mapper = mapper;
        this.canonical = mapper.copy().configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
    }

    public String write(Object o) {
        try {
            return mapper.writeValueAsString(o);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("JSON serialisation failed", e);
        }
    }

    public <T> T read(String s, Class<T> type) {
        if (s == null || s.isBlank()) return null;
        try {
            return mapper.readValue(s, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("JSON parse failed", e);
        }
    }

    public <T> T read(String s, TypeReference<T> type) {
        if (s == null || s.isBlank()) return null;
        try {
            return mapper.readValue(s, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("JSON parse failed", e);
        }
    }

    public List<String> stringList(String s) {
        List<String> l = read(s, new TypeReference<List<String>>() {});
        return l == null ? List.of() : l;
    }

    public Map<String, Object> map(String s) {
        return read(s, new TypeReference<Map<String, Object>>() {});
    }

    /** Key-order-independent JSON used to compare idempotent request payloads. */
    public String canonical(Object o) {
        try {
            Object normalised = mapper.readValue(mapper.writeValueAsString(o), Object.class);
            return canonical.writeValueAsString(normalised);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("JSON canonicalisation failed", e);
        }
    }
}
