# Cursos e Meu aprendizado — contrato LOCAL da fase 4

Curso pertence a uma mentora aprovada; nasce rascunho. A dona adiciona módulos e aulas, ordena, edita e publica pelo detalhe acessível em Aprendizado. Cada aula exige texto simples ou link HTTPS validado (sem HTML executável ou incorporação). Publicar exige ao menos uma aula e nenhum módulo vazio. Cursos legados não são publicados automaticamente.

GET /cursos é descoberta; GET /cursos/minhas usa inscrições da estudante autenticada. GET /cursos/{id} entrega conteúdo à dona ou inscrita enquanto publicado. Rascunhos são ocultos a terceiros, mas uma inscrita mantém indicação de indisponibilidade e seu progresso. Nenhuma leitura inscreve ou conclui aula. Mentoras não se matriculam no recorte desta fase.

PUT /cursos/{id} exige dona, aprovação vigente, CSRF e versão atual; versão antiga retorna409. IDs de módulos/aulas são validados dentro do respectivo pai. Ordem vem da posição no formulário. Reordenar/renomear preserva conclusões; alterar texto/link apaga as conclusões daquela aula, exigindo nova conclusão. Remover conteúdo apaga os progressos correspondentes. São decisões locais revisáveis, explicitadas no editor.

PUT /cursos/{id}/inscricao e PUT /cursos/{id}/aulas/{aulaId}/conclusao são idempotentes. A identidade vem da sessão, nunca de estudanteId enviado pelo cliente. Conta e curso são travados na transação; constraints UNIQUE reforçam unicidade. Conclusão exige inscrição, publicação e aula do curso. Falha de commit reverte progresso. Conclusão do curso é calculada: todas as aulas atuais concluídas e total maior que zero. Continuar abre a primeira pendente na ordem; concluídos podem revisitar a primeira aula.

Persistência SQL: curso/modulo_curso/aula_curso/inscricao_curso/progresso_curso, migração versionada database/migrations/20261114_cursos_aprendizado.sql. Aplicada somente no PostgreSQL18 isolado da fase4. Exclusão de estudante limpa seus vínculos; exclusão da dona remove seus cursos e vínculos dentro da exclusão transacional existente. Auditoria de conta e evidências administrativas anteriores são preservadas.

Erros mantêm edição; resultado incerto orienta conferir a versão salva antes de repetir. Inscrição/conclusão podem ser repetidas sem duplicar. Guard de saída protege navegação Angular com edição aberta; recarregar/fechar navegador não tem recuperação de rascunho. Sem persistência falsa em localStorage.

Limites: conclusão autodeclarada, sem avaliação, certificado, pagamento, checkout, marketplace, player, upload ou streaming. Sem rematrícula/desistência nesta fase. Catálogo sem paginação no servidor; DTO carrega estrutura com consultas por curso/módulo, logo desempenho em escala não foi provado. Não há histórico de revisões da aula. Atualizar conteúdo invalida progresso atual, mas não constitui certificado versionado. Link HTTPS é validação de formato, não garantia de disponibilidade do destino; example.test nas fixtures é fictício e não foi acessado.

Academy foi somente lida (docs/visao-geral-acesso-progresso.md e docs/entrada-aluno-incremento.md): princípios de matrícula explícita, retomada da primeira pendente e progresso individual. Nenhum código/dado/marca/arquitetura copiado; nenhum acesso ao banco/serviço Academy. Hipatec permanece Angular/Ionic/Spring/PostgreSQL. Não foi necessário consultar Hotmart.

Correção da auditoria P2: conclusão exige body {versao} da leitura do curso. Sob a mesma trava, versão diferente retorna409 antes de gravar, inclusive retry atrasado após invalidação. A UI conserva pendência e oferece Recarregar conteúdo, sem concluir automaticamente. Versão é do curso inteiro: até reordenação/renomeação exige releitura numa aba antiga, embora progresso existente continue preservado.
