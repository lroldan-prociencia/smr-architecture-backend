package com.smr.template;

import org.apache.ibatis.annotations.Mapper;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Punto de entrada del microservicio. Ubicado en el paquete raíz para que el escaneo de
 * componentes abarque todos los módulos ({@code domain}, {@code application},
 * {@code infrastructure} y {@code api}).
 */
@SpringBootApplication
@MapperScan(basePackages = "com.smr.template.infrastructure", annotationClass = Mapper.class)
public class ServiceTemplateApplication {

    public static void main(String[] args) {
        SpringApplication.run(ServiceTemplateApplication.class, args);
    }
}
