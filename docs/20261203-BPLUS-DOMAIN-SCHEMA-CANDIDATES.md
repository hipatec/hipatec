# B+ schema candidates — not part of Cutover A

`20261203_administrador_schema.sql` is intentionally restricted to administration, identity/recovery and moderation/denúncia. It must not create product domain artifacts.

## Reconciliation result from the actual JPA scan

The backend has 26 `@Entity` mappings. The exact observed Neon catalogue has 13 base tables, but runtime also maps tables/columns outside the admin scope. A full `ddl-auto=validate` cannot be reported green after A alone. The following separate candidates are required before deploying code paths that load those entities:

| Candidate | JPA mappings reconciled | Existing local source migrations to reconcile/rebuild as fail-closed candidate | Runtime consequence if omitted |
|---|---|---|---|
| B-course-content | `Curso`, `ModuloCurso`, `AulaCurso`, `InscricaoCurso`, `ProgressoCurso` | `20261113_create_curso_extend_mentoria.sql`, `20261114_cursos_aprendizado.sql`, `20261115_aulas_tipo.sql`, `20261115_cursos_mentora_aprendiz.sql`, `20261126_catalogo_capas.sql` | Course catalogue, enrollment, progress and protected lesson paths fail Hibernate validation or at runtime. |
| C-events-mentoring | `Mentoria`, `Evento`, `EventoMentoria`, `InscricaoMentoria`, `InscricaoEvento` | `20261114_mentorias_eventos_participacao.sql`, `20261115_eventos_modo_capacidade.sql`, `20261116_mentorias_mentora_aprendiz.sql` | Event/mentoring creation, capacity, participation and schedule paths are not deployable. |
| D-community-media | `ComentarioMidia` (and Firebase-backed `Post`, `Comentario`, `Repost`, `FeedItem`) | `20261126_comentario_midia.sql`; Firebase mappings require their own RTDB reconciliation, not PostgreSQL DDL guessed from JPA | Attachment persistence and community media paths remain blocked. |
| E-onboarding | `OnBoarding` | `20261202_onboarding_estudante_bigint.sql` after a type/identity/constraint reconciliation against `onboarding_respostas` | Onboarding writes/reads remain incompatible. |
| F-vagas | `Vaga` | product-entity baseline plus author-field migration must be reconstructed from the mapping and observed catalogue | Vaga ownership paths remain blocked. |

## Required candidate gate (each domain)

1. Freeze writers and capture a fresh production catalogue for only the candidate tables and dependent keys.
2. Reconcile every JPA field to table, type, length, nullability, default, generated identity, constraints and indexes; do not infer foreign keys.
3. Write a separate transactional fail-closed migration with lock/statement timeouts, preflight, drift validation, rerun test and rollback/backup procedure.
4. Apply candidate migrations in a disposable PostgreSQL schema seeded from that catalogue, then run the **full** Spring entity scan with `ddl-auto=validate` and exercised HTTP paths for that domain.
5. Only then include the candidate in a later production cutover. No candidate is authorized by Cutover A.

## Explicit exclusions from A

No operation for course, modules, lessons, course enrollments/progress, mentoring/event participation, media/comment content, onboarding, or vaga is contained in A. This preserves the review boundary rather than silently discarding required runtime schema.

## Exact ordered local runbook

This local test proves the mechanism only. No production DDL was applied or authorized. Cutover A does not authorize B+; production execution requires separate explicit authorization.

1. Obtain a fresh, metadata-only production catalogue and authorization for that read and the local rehearsal. Reconcile it against the observed baseline of **13 tables / 109 columns**; resolve drift before proceeding.
2. Freeze writers and verify a backup before proceeding.
3. Prepare disposable PostgreSQL from the observed 13-table / 109-column catalogue, using metadata only and no production data or secrets.
4. Apply the reviewed files' exact bytes with `psql` and `ON_ERROR_STOP=1`, in **one transaction per file**, in this literal order (do not substitute the source migrations listed above):
   1. `20261203_administrador_schema.sql` (A).
   2. B course (`B-course-content`).
   3. C events (`C-events-mentoring`).
   4. D community media (`D-community-media`).
   5. E onboarding (`E-onboarding`).
   6. F vagas (`F-vagas`).
5. Run the full `HipatecApplication` with `ddl-auto=validate`, then pass a non-destructive HTTP gate against the disposable environment.
6. Read back the resulting catalogue and gate evidence against the reviewed expectations. Keep writers frozen pending explicit production authorization; local success is not that authorization.

Rollback posture: a failed transaction rolls back that file; stop the sequence on failure. Earlier committed files remain committed. After commit, perform no destructive rollback: restore the verified backup to an isolated target / revert to a compatible application, as appropriate.
