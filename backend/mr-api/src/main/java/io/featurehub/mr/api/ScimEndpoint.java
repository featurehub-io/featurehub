package io.featurehub.mr.api;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a SCIM endpoint (under /scim/v2), where an identity provider manages people. Only a SCIM token
 * (`fhs_`) is accepted there, and only while SCIM is turned on. While it is off, every call gets 404, whatever it
 * carries. A SCIM token is refused everywhere else.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface ScimEndpoint {
}
