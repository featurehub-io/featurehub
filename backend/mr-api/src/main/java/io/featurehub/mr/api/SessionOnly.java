package io.featurehub.mr.api;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks an operation that only an interactive session may call, never a token of any scope: logging out, and
 * creating, changing or revoking tokens. A leaked token therefore can't make more tokens, extend itself or revoke
 * others to hide its tracks. Attach it in the component spec with x-java-annotations.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface SessionOnly {
}
