package com.trustdesk.service;

import com.trustdesk.model.Models.ToolDefinition;
import com.trustdesk.repo.CatalogRepository;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/** Cached view of the tool catalog (it only changes when the seeder runs). */
@Component
public class ToolCatalog {
    private final CatalogRepository catalog;
    private volatile List<ToolDefinition> cache;

    public ToolCatalog(CatalogRepository catalog) { this.catalog = catalog; }

    public List<ToolDefinition> all() {
        List<ToolDefinition> c = cache;
        if (c == null || c.isEmpty()) {
            c = catalog.listTools();
            cache = c;
        }
        return c;
    }

    public Optional<ToolDefinition> find(String name) {
        return all().stream().filter(t -> t.toolName().equals(name)).findFirst();
    }

    public void reload() { cache = null; }
}
