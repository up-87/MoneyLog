package it.pieper.moneylog.config

import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.annotation.EnableScheduling

/** Runs the jobs marked @Scheduled: clearing expired sessions and old moderation data, delivering to the sister app. */
@Configuration
@EnableScheduling
class SchedulingConfiguration
