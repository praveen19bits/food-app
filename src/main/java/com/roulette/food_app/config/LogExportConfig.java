package com.roulette.food_app.config;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Component;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.instrumentation.logback.appender.v1_0.OpenTelemetryAppender;

/**
 * Connects the appender in {@code logback-spring.xml} to OpenTelemetry, which sends the log
 * lines on with the ID of their trace (UC-047). Logback starts before Spring does, so the
 * appender can't find it by itself. It keeps the lines written until then, and sends them too.
 */
@Component
public class LogExportConfig implements InitializingBean {

    private final OpenTelemetry openTelemetry;

    public LogExportConfig(OpenTelemetry openTelemetry) {
        this.openTelemetry = openTelemetry;
    }

    @Override
    public void afterPropertiesSet() {
        OpenTelemetryAppender.install(openTelemetry);
    }
}
