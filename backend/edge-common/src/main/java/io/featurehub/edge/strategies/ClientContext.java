package io.featurehub.edge.strategies;

import io.featurehub.edge.KeyParts;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The client attributes are expected to be in the format key=val where val is url-encoded. It can
 * have multiple values separated by commas and there can be multiple headers.
 */
public class ClientContext {
  public Map<String, List<String>> attributes = new HashMap<>();
  public static final String USERKEY = "userkey";
  /** the SDKs send the session key as "session" (StrategyAttributeWellKnownNames) */
  public static final String SESSIONKEY = "session";
  public final boolean isClientEvaluation;

  public ClientContext(boolean isClientEvaluation) {
    this.isClientEvaluation = isClientEvaluation;
  }

  /**
   * rollout-strategies spec, inputs.context.default_percentage_key: the session if there is one, else the
   * user key; a list is its values joined with ",". Null if neither is set, or it is empty.
   */
  String defaultPercentageKey() {
    List<String> uKey = attributes.get(SESSIONKEY);

    if (uKey == null) {
      uKey = attributes.get(USERKEY);
    }

    String key = uKey == null ? null : String.join(",", uKey);

    return (key == null || key.isEmpty()) ? null : key;
  }

  public static ClientContext decode(List<String> headers, List<KeyParts> apiKeys) {
    ClientContext strategy = new ClientContext(apiKeys.stream().anyMatch((k) -> k.getServiceKey().contains("*")));

    if (headers != null) {
      for (String header : headers) {
        for (String part : header.split(",")) {
          int pos = part.indexOf("=");
          if (pos != -1) {
            String key = URLDecoder.decode(part.substring(0, pos), StandardCharsets.UTF_8);
            String val = URLDecoder.decode(part.substring(pos + 1), StandardCharsets.UTF_8);
            List<String> vals;
            if (val.contains(",")) {
              // -1 keeps empty elements: "a," is [a, ""] (featurehub-protocol.yaml x_featurehub_header)
              vals = Arrays.asList(val.split(",", -1));
            } else {
              vals = Collections.singletonList(val);
            }

            strategy.attributes.put(key, vals);

            // max 30 attributes
            if (strategy.attributes.size() >= 30) {
              return strategy;
            }
          }
        }
      }
    }

    return strategy;
  }

  @Nullable
  public List<String> get(String key) {
    List<String> val = attributes.get(key);

    if (val == null || val.isEmpty()) {
      return null;
    }

    return val;
  }

  @NotNull
  public List<String> get(String key, @NotNull String defaultValue) {
    List<String> val = attributes.get(key);

    if (val == null || val.isEmpty()) {
      return List.of(defaultValue);
    }

    return val;
  }

  public String makeEtag() {
    return Integer.toHexString(attributes.hashCode());
  }
}
