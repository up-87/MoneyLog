# Database migration policy

During the first development phase, create a new versioned Flyway migration for every schema or
data change. Do not rewrite migrations already applied to a development database.

- At the end of the first development phase, consolidate the changes into one
  `V1__setup_database.sql` creation script containing the complete schema and initial data.
- This one-time consolidation changes Flyway history and checksums. Use fresh development databases
  afterwards, or plan a separate transition for databases with prior migration history; do not
  expect those databases to upgrade through the rewritten V1.
- After consolidation, keep V1 immutable. Every later schema or data change gets the next immutable
  additive `V<n>__description.sql` file.
- Keep data transformations self-contained and deterministic in the migration. Do not derive
  persisted values through Kotlin enums, mappers, services, or other mutable application code.
- Test a clean setup during development and after consolidation; after consolidation, test upgrades
  as well.
