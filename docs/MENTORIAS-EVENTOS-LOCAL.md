# Mentorias e inscrições em eventos — contrato LOCAL fase 3

Migração manual versionada: `database/migrations/20261114_mentorias_eventos_participacao.sql`, após as migrações anteriores. Sem aplicação remota. Dados novos permanecem em SQL; sessão e localStorage não são fonte de participação.

## Mentorias

- Mentora aprovada cria (contrato anterior de requisicaoId preservado), edita somente as próprias e encerra de forma definitiva. Edição exige a versão recebida; conflito retorna 409, sem sobrescrever. É permitido corrigir descrição e adicionar gravação depois do encerramento; não existe reabertura.
- `GET /mentorias` é catálogo autenticado, `GET /mentorias/minhas` seleciona diretamente mentorias da dona ou inscrições da estudante. Não se conta catálogo como matrícula.
- `PUT /mentorias/{id}/participacao` recebe ATIVA ou CANCELADA. Apenas estudantes. Inscrição única por estudante/mentoria; criação padrão fecha vagas (capacidade 0). Dona configura capacidade total, nunca abaixo da ocupação ativa.
- Estado da mentoria ABERTA/ENCERRADA e da inscrição ATIVA/CANCELADA são distintos. ATIVA em mentoria encerrada é apresentada como ENCERRADA, sem certificar conclusão. Progresso legado não é calculado artificialmente.
- Cancelamento é definitivo: mantém a linha mínima de participação; inclusive pedido de cancelamento antes da ativação cria marcador. Retry atrasado de ATIVA não ressuscita inscrição. Não há reingresso nem lista de espera nesta fase.
- Recorte dos encontros: um próximo encontro opcional por mentoria, com data/hora civil America/Sao_Paulo, link HTTPS externo e link de gravação opcional. Links só retornam à dona e inscritas não canceladas. Encerradas mantêm acesso à gravação. Nenhuma chamada aos links é feita pelo servidor. Pode haver inscrição enquanto a mentoria estiver aberta, inclusive após a data de seu encontro; a dona controla o encerramento.
- A tabela legada `evento_mentoria` não foi convertida em uma série de encontros: esta fase não oferece séries, controle de presença, upload, player, streaming, chat, notificação ou certificado. Não chamar esse recorte de plataforma completa de aulas.

## Eventos pessoais e compartilhados

- Visibilidade continua PRIVADO/PUBLICO; público significa compartilhado com pessoas autenticadas. Inscrever nunca altera visibilidade. Estudantes continuam criando somente privados.
- Eventos existentes/novos têm capacidade 0 até a dona configurar `PUT /eventos/{id}/capacidade` (capacidade e versão). Apenas compartilhados ABERTO podem receber capacidade; a dona não ocupa vaga nem pode se inscrever.
- Sessões válidas de estudantes ou mentoras aprovadas podem se inscrever em compartilhados com vagas e início futuro. Evento com horário usa esse horário em America/Sao_Paulo; dia inteiro permanece elegível até o fim do dia civil.
- Participação por perfil evita colisão entre IDs de estudante e mentora. Única por evento/perfil; ATIVA/CANCELADA, com o mesmo cancelamento definitivo e proteção contra retry atrasado.
- `POST /eventos/{id}/cancelar` é exclusivo da dona e idempotente. Cancelamento do evento é definitivo e projeta CANCELADA_PELO_EVENTO para as inscritas. Contagem conservada representa inscrições registradas; evento cancelado não recebe novas inscrições nem aparece na agenda ativa.
- Listagem mensal ainda mostra eventos públicos disponíveis para descoberta, mas agenda e marcadores do calendário consideram somente próprios não cancelados ou inscrições ATIVA. Encontros de mentoria aparecem em seção própria e no calendário, sem virar evento pessoal público.

## Concorrência, privacidade e exclusão

Mutações travam/releem a conta e revalidam sessão, depois travam/releem mentoria/evento no PostgreSQL até o commit. A última vaga, redução de capacidade, cancelamento e encerramento são serializados no mesmo alvo. UNIQUE é defesa adicional; sem contagem no cliente como autoridade. Leituras do catálogo agregam inscrições em lote para evitar nova consulta por item. Não há paginação do catálogo legado nesta fase.

Todas as mutações exigem sessão/CSRF. Papel, titularidade, privacidade e capacidade são conferidos no servidor, independentemente dos botões. Conta excluída remove inscrições de eventos próprias e das atividades que organizava dentro da transação de exclusão existente; FK com cascade reforça essa limpeza em PostgreSQL. Tombstones e evidências de moderação da fase 2 permanecem intactos. Cancelamento não é anonimização nem definição de retenção jurídica.

A UI evita duplo envio, aplica prazo de 15 segundos e apresenta resultado incerto sem confirmar sucesso. Inscrição/cancelamento/encerramento podem ser repetidos sem duplicação. Edição incerta mantém texto/versão: é preciso atualizar/conferir e reabrir a edição da versão vigente antes de reaplicar, para não sobrescrever uma alteração concorrente.

## Operação local

API isolada 127.0.0.1:18696, PostgreSQL18 127.0.0.1:18632, RTDB emulado 127.0.0.1:18902, prévia http://localhost:14692. Ferramentas/evidência na pasta externa `overnight-20261113/03-mentorias-eventos-*`. Prévia não é produção nem o acesso persistente da fase05. Academy e serviços das fases anteriores não foram alterados. Nenhum envio real de e-mail ou serviço remoto.

## Decisão funcional — refinement-20261115 fase 4 (mentoria ao vivo)

- **Modalidade única suportada: ao vivo.** `formato` (Online/Presencial/Híbrido) diz *onde* o encontro acontece; não é modalidade ao vivo/gravada. Mentoria gravada/assíncrona **não** é oferecida: não há campo, rota nem card para isso, e o link de gravação continua sendo material opcional de uma mentoria ao vivo, não um curso com outro rótulo.
- **Encontro externo no Google Meet, fornecido pela mentora.** Sem Calendar/OAuth, embed, SDK, servidor de mídia ou criação automática de sala. A Hipatec não autentica a pessoa no Meet, não controla admissão e não registra presença.
- Regras no servidor (`MentoriaService.editar`, 400 sem gravar): link do encontro só `https://meet.google.com/xxx-xxxx-xxx`, sem porta, parâmetros ou fragmento (evita expor dados na URL); `Presencial` não aceita link; link exige data/hora; data **alterada** precisa ser futura em America/Sao_Paulo (data já registrada pode ficar no passado para corrigir descrição/gravação). A UI espelha as regras e o servidor continua sendo a autoridade.
- **Transição de registros anteriores** (rodada 3): link gravado pelo contrato antigo (qualquer HTTPS) continua aceito enquanto link e formato não mudarem, para não travar edições não relacionadas; trocar o link ou o formato aplica a regra nova. Apagar a data de mentoria com link é sempre recusado (só registro antigo que já estava sem data mantém link sem data). A UI chama esse link de "Abrir link do encontro", sem rótulo ou limites do Meet, e a gestão o identifica como "link externo anterior".
- "Agora" é sempre o horário civil de America/Sao_Paulo, independente do fuso da JVM ou do aparelho (testado com JVM em UTC/Asia/Tokyo, Karma com TZ=UTC/Asia/Tokyo e navegador emulando Asia/Tokyo).
- Acesso inalterado: links só para a dona e inscritas não canceladas; catálogo mostra data e formato, nunca o link.
- Limites exibidos (conferidos em support.google.com/meet/answer/7317473 pelo coordenador em 2026-11-15): conta pessoal até 100 participantes; 3+ pessoas até 60 min; 1:1 até 24 h; gravação não faz parte do uso gratuito. Não bloqueamos capacidade por isso, porque contas Workspace têm outros limites.
- **Pendentes por decisão jurídica/provedor:** política de consentimento e retenção de gravações (hoje só aviso na UI); local do encontro presencial (sem campo; endereço na descrição pública seria exposição); confirmação de conta Google organizadora; JaaS/LiveKit não aprovados. Sem migração nova nesta fase (nenhum campo novo).
