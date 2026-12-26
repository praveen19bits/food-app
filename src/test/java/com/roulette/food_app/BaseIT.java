package com.roulette.food_app;

import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.roulette.food_app.config.TestcontainersConfiguration;

// Tests run the jobs themselves, so that no job changes the data behind their back.
@SpringBootTest(webEnvironment = RANDOM_PORT, properties = "app.jobs.enabled=false")
@Import(TestcontainersConfiguration.class)
@AutoConfigureRestTestClient
@Sql("/clean-database.sql")
public abstract class BaseIT {

    @Autowired
    protected RestTestClient restTestClient;
}
