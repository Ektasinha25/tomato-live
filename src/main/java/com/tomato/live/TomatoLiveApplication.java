package com.tomato.live;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling   // lets @Scheduled methods run (used by OfflineRiderSweeper)
public class TomatoLiveApplication {

	public static void main(String[] args) {
		SpringApplication.run(TomatoLiveApplication.class, args);
	}

}
