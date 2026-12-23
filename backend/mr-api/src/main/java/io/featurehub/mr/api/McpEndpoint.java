package io.featurehub.mr.api;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks the MCP endpoint: only an MCP access token may call it, and an MCP access token may call nothing else. Every
 * MCP message is a POST to the same place, so the rule that a read is a GET can't apply: each tool checks its own
 * scope instead.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface McpEndpoint {
}
