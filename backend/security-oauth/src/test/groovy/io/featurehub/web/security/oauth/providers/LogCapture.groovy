package io.featurehub.web.security.oauth.providers

import org.apache.logging.log4j.Level
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.core.LogEvent
import org.apache.logging.log4j.core.LoggerContext
import org.apache.logging.log4j.core.appender.AbstractAppender
import org.apache.logging.log4j.core.config.LoggerConfig
import org.apache.logging.log4j.core.config.Property

import java.util.concurrent.CopyOnWriteArrayList

/** what is logged under a logger, until it is stopped. The logger must have no configuration of its own. */
class LogCapture extends AbstractAppender {
  private final List<String> messages = new CopyOnWriteArrayList<>()
  private final String logger

  LogCapture(String logger) {
    super("capture-" + UUID.randomUUID(), null, null, true, Property.EMPTY_ARRAY)
    this.logger = logger
    start()
    def ctx = (LoggerContext) LogManager.getContext(false)
    // one of its own, as with no test log configuration only errors are logged
    def config = new LoggerConfig(logger, Level.ALL, true)
    config.addAppender(this, Level.ALL, null)
    ctx.configuration.addLogger(logger, config)
    ctx.updateLoggers()
  }

  @Override
  void append(LogEvent event) {
    messages.add(event.message.formattedMessage)
  }

  int count(String expected) { messages.count { it.contains(expected) } }

  /** true once something logged contains [expected]: the test configuration logs on another thread */
  boolean logged(String expected) {
    def deadline = System.currentTimeMillis() + 5000
    while (count(expected) == 0 && System.currentTimeMillis() < deadline) Thread.sleep(10)
    return count(expected) > 0
  }

  @Override
  void stop() {
    def ctx = (LoggerContext) LogManager.getContext(false)
    ctx.configuration.removeLogger(logger)
    ctx.updateLoggers()
    super.stop()
  }
}
