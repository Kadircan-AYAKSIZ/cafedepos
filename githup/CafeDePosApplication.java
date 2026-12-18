package com.cafedepos;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;

// Giriş kontrolünü UserService.login yapar; Spring Boot'un hazır "user" kullanıcısı (konsoldaki
// "Using generated security password") gerekmez, kapatılır.
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class CafeDePosApplication {

    public static void main(String[] args) {
        SpringApplication.run(CafeDePosApplication.class, args);
    }
}
