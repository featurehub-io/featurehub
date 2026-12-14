package io.featurehub.jersey.config;

import com.fasterxml.jackson.core.JsonParseException;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Provider
public class LocalExceptionMapper implements ExceptionMapper<Exception> {
  private static final Logger log = LoggerFactory.getLogger(LocalExceptionMapper.class);

  @Override
  public Response toResponse(Exception exception) {
    if (exception instanceof WebApplicationException) {
      Response response = ((WebApplicationException) exception).getResponse();

      if (response.getStatus() >= 500) { // special callout to all our 5xx in the house.
        log.error("Error HTTP {} for {}", response.getStatus(), response.getLocation(), exception);
      } else if (!(exception instanceof NotFoundException)) {
        log.warn("Failed HTTP {} for {}", response.getStatus(), response.getLocation(), exception);
      }

      return response;
    }

    // a request body that isn't valid JSON, or doesn't fit the type it is read into, is the client's mistake. These
    // are only thrown reading: a response that can't be written is a JsonMappingException of another kind, and a 500
    if (exception instanceof JsonParseException || exception instanceof MismatchedInputException) {
      log.debug("Malformed request body", exception);
      return Response.status(Response.Status.BAD_REQUEST).build();
    }

    log.error("Failed jersey request", exception);
    return Response.status(Response.Status.INTERNAL_SERVER_ERROR).build();
  }
}
