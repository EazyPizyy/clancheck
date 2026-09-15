package com.clancheck.command;

import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * Поддерживаемые провайдеры нейросетей.
 */
public enum AiProvider {
    GEMINI("gemini", "Google Gemini", true),
    OPENAI("openai", "OpenAI (GPT-4o-mini)", true),
    DEEPSEEK("deepseek", "DeepSeek", true),
    OPENROUTER("openrouter", "OpenRouter", true),
    OLLAMA("ollama", "Ollama (локально)", false);

    private final String id;
    private final String displayName;
    private final boolean requiresApiKey;

    AiProvider(String id, String displayName, boolean requiresApiKey) {
        this.id = id;
        this.displayName = displayName;
        this.requiresApiKey = requiresApiKey;
    }

    public String getId() {
        return id;
    }

    public String getDisplayName() {
        return displayName;
    }

    public boolean requiresApiKey() {
        return requiresApiKey;
    }

    public static AiProvider fromId(String id) {
        if (id == null) return null;
        String clean = id.trim().toLowerCase();
        for (AiProvider p : values()) {
            if (p.id.equals(clean)) return p;
        }
        return null;
    }

    public static boolean isValid(String id) {
        return fromId(id) != null;
    }

    public static String getAvailableProvidersString() {
        return Arrays.stream(values())
                .map(p -> "§f" + p.id + "§7")
                .collect(Collectors.joining(", "));
    }
}
