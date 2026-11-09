package com.workix.identity;

import org.springframework.security.access.prepost.PreAuthorize;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Allows the call only when the logged-in user has the given permission; otherwise the API returns
 * 403 {@code ACCESS_DENIED}. Put it on controller or service methods (or on a class for all its methods).
 * <pre>{@code
 * @PostMapping
 * @RequiresPermission(Permission.WORK_ORDER_MANAGE)
 * WorkOrderDto create(@Valid @RequestBody CreateWorkOrderRequest request) { ... }
 * }</pre>
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@PreAuthorize("hasAuthority('{value}')")
public @interface RequiresPermission {

    Permission value();
}
