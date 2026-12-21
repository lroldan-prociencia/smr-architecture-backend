/**
 * Servicios de aplicación (casos de uso) que orquestan los puertos del dominio.
 *
 * <p>Son clases Java planas, sin anotaciones de Spring: se instancian como {@code @Bean} en
 * {@code service-template-bootstrap} ({@code com.smr.template.config}). La transaccionalidad se aplica
 * fuera de este módulo (adaptadores de {@code service-template-infrastructure} o configuración en
 * {@code service-template-bootstrap}).
 */
package com.smr.template.application.service;
