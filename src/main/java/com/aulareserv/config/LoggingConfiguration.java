package com.aulareserv.config;

import static tech.jhipster.config.logging.LoggingUtils.addContextListener;
import static tech.jhipster.config.logging.LoggingUtils.addLogstashTcpSocketAppender;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.ConsoleAppender;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.Map;
import net.logstash.logback.composite.GlobalCustomFieldsJsonProvider;
import net.logstash.logback.composite.loggingevent.ArgumentsJsonProvider;
import net.logstash.logback.composite.loggingevent.LogLevelJsonProvider;
import net.logstash.logback.composite.loggingevent.LoggerNameJsonProvider;
import net.logstash.logback.composite.loggingevent.LoggingEventFormattedTimestampJsonProvider;
import net.logstash.logback.composite.loggingevent.LoggingEventJsonProviders;
import net.logstash.logback.composite.loggingevent.MdcJsonProvider;
import net.logstash.logback.composite.loggingevent.MessageJsonProvider;
import net.logstash.logback.composite.loggingevent.StackTraceJsonProvider;
import net.logstash.logback.composite.loggingevent.ThreadNameJsonProvider;
import net.logstash.logback.encoder.LoggingEventCompositeJsonEncoder;
import net.logstash.logback.stacktrace.ShortenedThrowableConverter;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import tech.jhipster.config.JHipsterProperties;

/**
 * Configures structured JSON logging to stdout (Twelve-Factor Factor XI) reusing JHipster's
 * Logback + logstash-logback-encoder integration.
 *
 * Emits top-level JSON fields aligned with AulaReserv's ELK contract:
 * {@code timestamp, level, application, event, reservationId, spaceId, correlationId, message, ...}.
 * Never depends on ELK availability: the application writes strictly to stdout.
 */
@Configuration
public class LoggingConfiguration {

    public static final String JSON_CONSOLE_APPENDER_NAME = "JSON_CONSOLE";
    private static final String PLAIN_CONSOLE_APPENDER_NAME = "CONSOLE";

    public LoggingConfiguration(
        @Value("${spring.application.name}") String appName,
        @Value("${server.port}") String serverPort,
        JHipsterProperties jHipsterProperties,
        ObjectMapper mapper
    ) throws JsonProcessingException {
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        String normalizedAppName = appName != null ? appName.toLowerCase() : "aulareserv";

        Map<String, String> customFieldsMap = new LinkedHashMap<>();
        customFieldsMap.put("application", normalizedAppName);
        String customFields = mapper.writeValueAsString(customFieldsMap);

        JHipsterProperties.Logging loggingProperties = jHipsterProperties.getLogging();
        JHipsterProperties.Logging.Logstash logstashProperties = loggingProperties.getLogstash();

        if (loggingProperties.isUseJsonFormat()) {
            configureStructuredJsonConsoleAppender(context, customFields);
        }
        if (logstashProperties.isEnabled()) {
            Map<String, String> logstashFields = new LinkedHashMap<>(customFieldsMap);
            logstashFields.put("app_port", serverPort);
            addLogstashTcpSocketAppender(context, mapper.writeValueAsString(logstashFields), logstashProperties);
            addContextListener(context, mapper.writeValueAsString(logstashFields), loggingProperties);
        }
    }

    public static LoggingEventCompositeJsonEncoder createJsonEncoder(LoggerContext context, String customFields) {
        LoggingEventCompositeJsonEncoder encoder = new LoggingEventCompositeJsonEncoder();
        encoder.setContext(context);

        LoggingEventJsonProviders providers = new LoggingEventJsonProviders();
        providers.setContext(context);

        LoggingEventFormattedTimestampJsonProvider timestampProvider = new LoggingEventFormattedTimestampJsonProvider();
        timestampProvider.setFieldName("timestamp");
        timestampProvider.setPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'");
        timestampProvider.setTimeZone("UTC");
        providers.addTimestamp(timestampProvider);

        LogLevelJsonProvider levelProvider = new LogLevelJsonProvider();
        levelProvider.setFieldName("level");
        providers.addLogLevel(levelProvider);

        GlobalCustomFieldsJsonProvider<ILoggingEvent> globalFieldsProvider = new GlobalCustomFieldsJsonProvider<>();
        globalFieldsProvider.setCustomFields(customFields);
        providers.addGlobalCustomFields(globalFieldsProvider);

        MdcJsonProvider mdcProvider = new MdcJsonProvider();
        mdcProvider.addIncludeMdcKeyName("correlationId");
        providers.addMdc(mdcProvider);

        ArgumentsJsonProvider argumentsProvider = new ArgumentsJsonProvider();
        argumentsProvider.setIncludeStructuredArguments(true);
        argumentsProvider.setIncludeNonStructuredArguments(false);
        providers.addArguments(argumentsProvider);

        MessageJsonProvider messageProvider = new MessageJsonProvider();
        messageProvider.setFieldName("message");
        providers.addMessage(messageProvider);

        LoggerNameJsonProvider loggerProvider = new LoggerNameJsonProvider();
        loggerProvider.setFieldName("logger");
        loggerProvider.setShortenedLoggerNameLength(40);
        providers.addLoggerName(loggerProvider);

        ThreadNameJsonProvider threadProvider = new ThreadNameJsonProvider();
        threadProvider.setFieldName("thread");
        providers.addThreadName(threadProvider);

        StackTraceJsonProvider stackTraceProvider = new StackTraceJsonProvider();
        stackTraceProvider.setFieldName("stack_trace");
        ShortenedThrowableConverter throwableConverter = new ShortenedThrowableConverter();
        throwableConverter.setMaxDepthPerThrowable(20);
        throwableConverter.setShortenedClassNameLength(30);
        throwableConverter.setRootCauseFirst(true);
        stackTraceProvider.setThrowableConverter(throwableConverter);
        providers.addStackTrace(stackTraceProvider);

        encoder.setProviders(providers);
        encoder.start();
        return encoder;
    }

    private void configureStructuredJsonConsoleAppender(LoggerContext context, String customFields) {
        Logger rootLogger = context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        rootLogger.detachAppender(PLAIN_CONSOLE_APPENDER_NAME);
        rootLogger.detachAppender(JSON_CONSOLE_APPENDER_NAME);

        ConsoleAppender<ILoggingEvent> jsonConsoleAppender = new ConsoleAppender<>();
        jsonConsoleAppender.setContext(context);
        jsonConsoleAppender.setName(JSON_CONSOLE_APPENDER_NAME);
        jsonConsoleAppender.setTarget("System.out");
        jsonConsoleAppender.setEncoder(createJsonEncoder(context, customFields));
        jsonConsoleAppender.start();

        rootLogger.addAppender(jsonConsoleAppender);
    }
}
