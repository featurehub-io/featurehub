package io.featurehub.mr.auth;

import cd.connect.app.config.ConfigKey;
import cd.connect.app.config.DeclaredConfigResolver;
import cd.connect.context.ConnectContext;
import io.featurehub.lifecycle.RequestBaggage;
import io.featurehub.db.api.tokens.AccessTokenKind;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import org.glassfish.jersey.server.monitoring.ApplicationEvent;
import org.glassfish.jersey.server.monitoring.ApplicationEventListener;
import org.glassfish.jersey.server.monitoring.RequestEvent;
import org.glassfish.jersey.server.monitoring.RequestEventListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.net.InetAddress;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;


/**
 * This class intercepts all incoming method calls and checks to see if the method being invoked has
 * been declared in the OpenAPI as needing bearer authentication. If it finds that it has, then it checks the
 * header and sees if there is an auth token. If the token is there, and it is in the token repository, then
 * it sets it into the request's security context so the Resources can pick it up to determine who the user is.
 */

public class AuthApplicationEventListener implements ApplicationEventListener {
  private static final Logger log = LoggerFactory.getLogger(AuthApplicationEventListener.class);
  private static final String USER = "user";
  private final TokenAuthenticator tokenAuthenticator;

  @ConfigKey("audit.logging.user")
  protected Boolean addUserToLoggingContext = Boolean.FALSE;

  @Inject
  public AuthApplicationEventListener(TokenAuthenticator tokenAuthenticator) {
    this.tokenAuthenticator = tokenAuthenticator;

    DeclaredConfigResolver.resolve(this);
  }

  @Override
  public void onEvent(ApplicationEvent event) {
    // ignore
  }

  @Override
  public RequestEventListener onRequest(RequestEvent requestEvent) {
    // do not return an interceptor when running as the party server otherwise it slows the features API down
    if (requestEvent.getUriInfo().getPath() != null &&
        !requestEvent.getUriInfo().getPath().startsWith("/features")
    ) return new AuthRequestListener();

    return null;
  }

  private static final Pattern IP_LITERAL = Pattern.compile("[0-9A-Fa-f.:]{2,45}");

  /**
   * The first address of an X-Forwarded-For header, or null when it is missing, empty or not an IP address. Anything
   * else is dropped, so what the caller sends can't make the request fail when it is stored.
   */
  static String firstForwardedAddress(String forwarded) {
    if (forwarded == null) {
      return null;
    }
    final String first = forwarded.split(",", 2)[0].trim();
    if (!IP_LITERAL.matcher(first).matches()) {
      return null;
    }
    try {
      // parses the literal only, never looks a name up
      InetAddress.ofLiteral(first);
      return first;
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  static Map<Method, AuthInfo> methodRequiresAuth = new ConcurrentHashMap<>();

  static class AuthInfo {
    boolean requiresAuth;

    public AuthInfo(Method op) {
      requiresAuth = Arrays.stream(op.getParameterTypes()).anyMatch(p -> p == SecurityContext.class);
    }
  }

  class AuthRequestListener implements RequestEventListener {
    /*
     * The token is checked when the request is matched, before any message body is read, so a request without a valid
     * token is refused without its body being parsed. The logging user this sets is a thread-local on a pooled worker
     * thread, so it is cleared again when the request finishes: the next request on the thread must not be logged, or
     * recorded in the change log, as this caller.
     */
    @Override
    public void onEvent(RequestEvent event) {
      if (event.getType() == RequestEvent.Type.REQUEST_MATCHED) {
        authCheck(event);
      } else if (event.getType() == RequestEvent.Type.FINISHED && addUserToLoggingContext) {
        // ConnectContext stores an object as JSON under "json:" + the key, and its remove only takes the plain key
        ConnectContext.remove(USER);
        ConnectContext.remove(ConnectContext.JSON_PREFIX + USER);
      }
    }

    // WARNING: this does NOT deal with more than a single level of class with interfaces, it will not cope with
    // class inheritance
    private void authCheck(RequestEvent event) {
      final Method method = getMethod(event);
      AuthInfo requiresAuth = methodRequiresAuth.computeIfAbsent(method, (AuthInfo::new));

      if (!requiresAuth.requiresAuth) {
        return;
      }

      String authHeader = getHttpAuthHeader(event);
      String token = authHeader != null && authHeader.toLowerCase().startsWith("bearer ")
        ? authHeader.substring("bearer ".length()) : null;

      TokenDecision decision = tokenAuthenticator.authenticate(token, method,
        event.getContainerRequest().getMethod(), clientAddress(event), true);

      if (decision instanceof TokenDecision.Accepted accepted) {
        SessionToken value = accepted.getToken();
        if (value.kind == AccessTokenKind.SCIM) {
          // an identity provider, acting for the organisation rather than as a person
          final String tokenId = String.valueOf(value.tokenId);
          RequestBaggage.add(event.getContainerRequest(), "x-fh-scim", tokenId);
          if (addUserToLoggingContext) {
            ConnectContext.set(USER, Map.of("scim", tokenId));
          }
          event.getContainerRequest().setSecurityContext(new AuthHolder(value));
          return;
        }
        final String userId = value.person.getId().getId().toString();
        RequestBaggage.add(event.getContainerRequest(), "x-fh-uid", userId);
        if (value.kind == AccessTokenKind.PERSONAL && value.tokenId != null) {
          RequestBaggage.add(event.getContainerRequest(), "x-fh-pat", value.tokenId.toString());
        }
        if (addUserToLoggingContext) {
          ConnectContext.set(USER, Map.of("id", userId, "email", value.person.getEmail()));
        }
        event.getContainerRequest().setSecurityContext(new AuthHolder(value));
      } else {
        abort(event, ((TokenDecision.Rejected) decision).getResponse());
      }
    }

    /**
     * Where the request came from, only to show where a token was last used. Behind a proxy that is the first
     * X-Forwarded-For address, which the caller can set, so it is never used for any decision.
     */
    String clientAddress(RequestEvent event) {
      return firstForwardedAddress(event.getContainerRequest().getHeaderString("X-Forwarded-For"));
    }

    String getHttpAuthHeader(RequestEvent event) {
      return event.getContainerRequest().getHeaderString(HttpHeaders.AUTHORIZATION);
    }

    Method getMethod(RequestEvent event) {
      log.trace("request method: {}", event.getUriInfo().getPath());
      return event.getUriInfo().getMatchedResourceMethod().getInvocable().getHandlingMethod();
    }

    void abort(RequestEvent event, Response response) {
      event.getContainerRequest().abortWith(response);
    }

  }
}
