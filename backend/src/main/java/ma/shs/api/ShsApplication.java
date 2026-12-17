package ma.shs.api;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@EnableAsync // vérification asynchrone du justificatif (S3-A2)
public class ShsApplication {
    public static void main(String[] args) {
        SpringApplication.run(ShsApplication.class, args);
    }
}
