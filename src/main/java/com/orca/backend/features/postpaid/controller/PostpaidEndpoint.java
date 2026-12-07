package com.orca.backend.features.postpaid.controller;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.web.bind.annotation.RestController;

/**
 * Marks a postpaid controller and scopes {@code PostpaidExceptionHandler} to it. Routes stay registered when
 * {@code orca.postpaid.local-enabled=false}: {@link PostpaidModuleFilter} answers every {@code P/**} request with the 404
 * {@code Postpaid.ModuleDisabled} envelope instead (K6).
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@RestController
public @interface PostpaidEndpoint {
}
