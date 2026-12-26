package com.roulette.food_app.config;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.postgresql.PostgreSQLContainer;

@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    public PostgreSQLContainer postgresContainer() {
        return new PostgreSQLContainer("postgres:19-alpine").withReuse(true);
    }

    @Bean
    @ServiceConnection(name = "redis")
    public GenericContainer<?> redisContainer() {
        return new GenericContainer<>("redis:8-alpine").withExposedPorts(6379).withReuse(true);
    }

    @Bean
    public GenericContainer<?> photoStorageContainer() {
        return new GenericContainer<>("chrislusf/seaweedfs:4.59")
                .withCommand("server", "-s3", "-dir=/data", "-ip.bind=0.0.0.0", "-volume.max=10")
                .withEnv("AWS_ACCESS_KEY_ID", "food-app")
                .withEnv("AWS_SECRET_ACCESS_KEY", "food-app-secret")
                .withExposedPorts(8333)
                .waitingFor(Wait.forHttp("/healthz").forPort(8333))
                .withReuse(true);
    }

    @Bean
    public DynamicPropertyRegistrar photoStorageProperties(
            @Qualifier("photoStorageContainer") GenericContainer<?> photoStorage) {
        return registry -> registry.add(
                "app.photos.s3.endpoint",
                () -> "http://" + photoStorage.getHost() + ":" + photoStorage.getMappedPort(8333));
    }
}
