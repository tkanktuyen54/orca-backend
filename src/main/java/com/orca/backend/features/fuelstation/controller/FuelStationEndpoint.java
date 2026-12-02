package com.orca.backend.features.fuelstation.controller;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.RestController;

@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@RestController
@ConditionalOnProperty(prefix = "orca.fuel-stations", name = "local-enabled", havingValue = "true", matchIfMissing = true)
public @interface FuelStationEndpoint {
}
