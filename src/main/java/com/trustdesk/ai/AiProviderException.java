package com.trustdesk.ai;

/** The model provider failed, timed out, or returned something unusable. Callers fall back to the mock provider. */
public class AiProviderException extends RuntimeException {
    public AiProviderException(String message) { super(message); }

    public AiProviderException(String message, Throwable cause) { super(message, cause); }
}
