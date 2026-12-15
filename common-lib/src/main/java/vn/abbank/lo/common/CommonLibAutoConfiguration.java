package vn.abbank.lo.common;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Activates every cross-cutting component of common-lib in a service (constitution VI). */
@AutoConfiguration
@ComponentScan(basePackages = "vn.abbank.lo.common")
@EnableScheduling
public class CommonLibAutoConfiguration {}
