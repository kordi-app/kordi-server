package com.kordi_api;

import com.kordi_api.admin.AdminBootstrap;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class KordiApiApplication {

  public static void main(String[] args) {
    if (AdminBootstrap.requested(args)) {
      System.exit(AdminBootstrap.run(args));
      return;
    }
    SpringApplication.run(KordiApiApplication.class, args);
  }
}
