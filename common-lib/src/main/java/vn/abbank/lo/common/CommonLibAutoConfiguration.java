package vn.abbank.lo.common;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Activates every cross-cutting component of common-lib in a service (constitution VI). */
@AutoConfiguration(
    beforeName = {
      "org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration",
      "org.springframework.boot.autoconfigure.security.servlet.ServletWebSecurityAutoConfiguration",
      "org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration",
      // our package must be registered before JPA reads the entity/repository package list
      "org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration",
      "org.springframework.boot.autoconfigure.data.jpa.JpaRepositoriesAutoConfiguration"
    })
/** Registers common-lib's entities and repositories next to the service's own (outbox_event, inbox_event). */
@AutoConfigurationPackage(basePackages = "vn.abbank.lo.common")
@ComponentScan(basePackages = "vn.abbank.lo.common")
@EnableScheduling
public class CommonLibAutoConfiguration {}
