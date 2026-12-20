package io.featurehub.mr.api;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The scopes a personal access token must hold to call an operation that changes something: every one listed, or
 * "full". "full" alone means only a full token may call it. Reads (a GET, or an operation marked {@link ReadScope})
 * need no scope, and no token may call an operation marked {@link SessionOnly}.
 *
 * Every operation that isn't a read and isn't session only must have one, which the token scope coverage test checks.
 * Attach it in the component spec with x-java-annotations, e.g.
 * {@code x-java-annotations: "@io.featurehub.mr.api.TokenScope(\"features\")"}.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface TokenScope {
  String[] value();
}
