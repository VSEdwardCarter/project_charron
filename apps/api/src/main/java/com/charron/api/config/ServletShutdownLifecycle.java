package com.charron.api.config;

import org.apache.catalina.LifecycleException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.tomcat.TomcatWebServer;
import org.springframework.boot.web.server.WebServer;
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import java.util.Objects;

@Component
@ConditionalOnWebApplication(
        type = ConditionalOnWebApplication.Type.SERVLET
)
public final class ServletShutdownLifecycle
        implements SmartLifecycle {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(
                    ServletShutdownLifecycle.class
            );

    /*
     * Spring Boot 4.1.2:
     *
     * Graceful shutdown: 2147482623
     * Web-server stop:   2147481599
     *
     * Execute after connector shutdown and before
     * application bean destruction.
     */
    private static final int SHUTDOWN_PHASE =
            Integer.MAX_VALUE - 2049;

    private final ApplicationContext applicationContext;

    private volatile boolean running;

    public ServletShutdownLifecycle(
            ApplicationContext applicationContext
    ) {

        this.applicationContext =
                Objects.requireNonNull(applicationContext);
    }

    @Override
    public void start() {

        running = true;
    }

    @Override
    public void stop() {

        running = false;

        if (!(applicationContext instanceof
                ServletWebServerApplicationContext servletContext)) {

            return;
        }

        WebServer webServer =
                servletContext.getWebServer();

        if (!(webServer instanceof
                TomcatWebServer tomcatWebServer)) {

            return;
        }

        try {

            LOGGER.info(
                    "category=LIFECYCLE "
                            + "event=SERVLET_CONTAINER_STOP_STARTED"
            );

            tomcatWebServer.getTomcat().stop();

            LOGGER.info(
                    "category=LIFECYCLE "
                            + "event=SERVLET_CONTAINER_STOP_COMPLETED"
            );

        } catch (LifecycleException | RuntimeException exception) {

            LOGGER.error(
                    "category=LIFECYCLE "
                            + "event=SERVLET_CONTAINER_STOP_FAILED "
                            + "exceptionType={}",
                    exception.getClass().getSimpleName()
            );
        }
    }

    @Override
    public boolean isRunning() {

        return running;
    }

    @Override
    public int getPhase() {

        return SHUTDOWN_PHASE;
    }
}