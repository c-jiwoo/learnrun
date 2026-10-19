package com.learnrun

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication

@SpringBootApplication
@ConfigurationPropertiesScan
class LearnRunServerApplication

fun main(args: Array<String>) {
    runApplication<LearnRunServerApplication>(*args)
}
