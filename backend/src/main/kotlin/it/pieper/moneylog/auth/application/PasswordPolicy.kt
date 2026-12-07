package it.pieper.moneylog.auth.application

import it.pieper.loglib.auth.PasswordPolicy

/** The shared password rules; the app's own name is among the passwords refused. */
val passwordPolicy = PasswordPolicy("moneylog")
