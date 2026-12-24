package com.roulette.food_app.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;

import com.roulette.food_app.config.JpaConfig;
import com.roulette.food_app.config.TestcontainersConfiguration;
import com.roulette.food_app.entity.UserEntity;

@DataJpaTest
@Import({TestcontainersConfiguration.class, JpaConfig.class})
class UserRepositoryTests {

    @Autowired
    private UserRepository userRepository;

    @BeforeEach
    void cleanDatabase() {
        userRepository.deleteAllInBatch();
    }

    @Test
    void findsUserByEmail() {
        userRepository.saveAndFlush(new UserEntity("Ben", "ben@team42.com", "hashed"));

        assertThat(userRepository.findByEmail("ben@team42.com"))
                .hasValueSatisfying(user -> assertThat(user.getName()).isEqualTo("Ben"));
        assertThat(userRepository.findByEmail("nobody@team42.com")).isEmpty();
    }

    @Test
    void databaseRejectsASecondAccountWithTheSameEmail() {
        userRepository.saveAndFlush(new UserEntity("Ben", "ben@team42.com", "hashed"));

        assertThatThrownBy(() -> userRepository.saveAndFlush(new UserEntity("Impostor", "ben@team42.com", "hashed")))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uk_app_user_email");
    }
}
