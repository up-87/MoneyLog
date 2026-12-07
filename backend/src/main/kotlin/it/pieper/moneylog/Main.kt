package it.pieper.moneylog

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication
class MoneyLogApplication

fun main(args: Array<String>) {
    runApplication<MoneyLogApplication>(*args)
}
