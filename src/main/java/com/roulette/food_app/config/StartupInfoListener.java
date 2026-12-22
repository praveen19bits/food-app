package com.roulette.food_app.config;

import java.net.InetAddress;
import java.net.UnknownHostException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ansi.AnsiColor;
import org.springframework.boot.ansi.AnsiOutput;
import org.springframework.boot.ansi.AnsiStyle;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.web.server.WebServer;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Prints a friendly banner at startup showing the URLs where the application can be reached.
 */
@Component
public class StartupInfoListener implements ApplicationListener<ApplicationReadyEvent> {

    private static final Logger log = LoggerFactory.getLogger(StartupInfoListener.class);

    private String resolvePort(ApplicationContext context, Environment env) {
        if (context instanceof WebServerApplicationContext webServerContext) {
            WebServer webServer = webServerContext.getWebServer();
            if (webServer != null && webServer.getPort() > 0) {
                return String.valueOf(webServer.getPort());
            }
        }
        return env.getProperty("local.server.port", env.getProperty("server.port", "8080"));
    }

    @Override
    public void onApplicationEvent(ApplicationReadyEvent event) {
        Environment env = event.getApplicationContext().getEnvironment();

        String protocol = "true".equalsIgnoreCase(env.getProperty("server.ssl.enabled")) ? "https" : "http";
        String serverPort = resolvePort(event.getApplicationContext(), env);
        String contextPath = env.getProperty("server.servlet.context-path", "/");
        if (!contextPath.endsWith("/")) {
            contextPath = contextPath + "/";
        }

        String hostAddress = "localhost";
        try {
            hostAddress = InetAddress.getLocalHost().getHostAddress();
        } catch (UnknownHostException e) {
            log.warn("Could not determine host address, defaulting to 'localhost'");
        }

        String appName = env.getProperty("spring.application.name", "Application");
        String profiles = env.getActiveProfiles().length == 0
                ? String.join(", ", env.getDefaultProfiles())
                : String.join(", ", env.getActiveProfiles());

        String banner = AnsiOutput.toString(
                "\n",
                AnsiColor.GREEN, "----------------------------------------------------------\n",
                AnsiColor.GREEN, "  ", AnsiStyle.BOLD, appName, AnsiStyle.NORMAL,
                AnsiColor.GREEN, " is running! Access URLs:\n",
                AnsiColor.GREEN, "  Local:       ", AnsiColor.DEFAULT,
                protocol, "://localhost:", serverPort, contextPath, "\n",
                AnsiColor.GREEN, "  External:    ", AnsiColor.DEFAULT,
                protocol, "://", hostAddress, ":", serverPort, contextPath, "\n",
                AnsiColor.GREEN, "  API:         ", AnsiColor.DEFAULT,
                protocol, "://localhost:", serverPort, "/api\n",
                AnsiColor.GREEN, "  Actuator:    ", AnsiColor.DEFAULT,
                protocol, "://localhost:", serverPort, "/actuator\n",
                AnsiColor.GREEN, "  Profile(s):  ", AnsiColor.DEFAULT, profiles, "\n",
                AnsiColor.GREEN, "----------------------------------------------------------",
                AnsiColor.DEFAULT);

        log.info(banner);
    }
}
