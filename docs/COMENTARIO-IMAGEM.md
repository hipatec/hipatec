# Imagem em comentário e resposta — BLOCO6

Uma PNG/JPEG por comentário ou resposta, com texto obrigatório (500 unidades UTF-16).
Entrada até 5 MiB e 4096 × 4096 pixels; a imagem reencodificada também deve caber
em 5 MiB. SVG, PDF e vídeo não são aceitos. Reencodificação ImageIO elimina
metadados da entrada e bytes anexados. O tipo declarado deve coincidir com o decodificado.

`POST /posts/{post}/comment` mantém JSON para texto e aceita multipart com
`texto`, `requisicaoId`, `comentarioPaiId` opcional e exatamente um arquivo `imagem`.
Identidade vem da sessão; multipart rejeita campos extras. Não recebe URL de mídia.
O download `GET /posts/{post}/comments/{comentario}/imagem` exige sessão plena,
publicação/comentário existentes, toda a cadeia de pais existente, ausência de moderação
SQL pendente/concluída e correspondência de autoria/hash no armazenamento.
Responde bytes com MIME validado, `no-store` e `nosniff`. Sessão ausente: 401;
restrita: 403. Nenhuma URL pública do Cloudinary serve estas imagens.

## Persistência e limites

Migração nova: `database/migrations/20261126_comentario_midia.sql`.
Tabela `comentario_midia`: ID composto lógico post:comentário, post, comentário,
autora (ID do perfil), hash de intenção, hash dos bytes recebidos, MIME, bytes privados
`bytea` e data de criação. Os vínculos RTDB são verificados pela aplicação; não há
foreign key SQL que simule vínculo transacional entre os dois bancos.

Quotas conservadoras configuráveis:

- `hipatec.comentario-midia.quota-autor-bytes`: 20 MiB por autora.
- `hipatec.comentario-midia.quota-total-bytes`: 100 MiB no total da tabela.
- 20 tentativas de upload por autora a cada 15 minutos, por instância da API,
  usando o limitador existente. Antes de escala horizontal, a taxa precisa de contador compartilhado.

Quotas contam bytes processados, inclusive reservas pendentes. Uma trava consultiva
transacional PostgreSQL serializa reservas/quota entre instâncias. Cota esgotada retorna
507; taxa, 429. Parser conserva máximo de 5 MiB por arquivo e 6 MiB por requisição.
O mecanismo reutiliza PostgreSQL existente, sem serviço/chave nova. Isto não homologa
capacidade, custo, backup, banda ou disponibilidade da instalação de produção.

## Resultado incerto e reconciliação

SQL confirma os bytes antes da transação RTDB publicar sua referência. Não existe
transação distribuída: timeout pode deixar reserva SQL e transação RTDB em voo.
O ID de intenção por autora e publicação é único. Seu hash inclui publicação, pai,
texto normalizado e hash dos bytes recebidos. Retry alterado retorna 409; dois pedidos
concorrentes iguais conservam uma reserva e um comentário.

O compositor mantém a closure com arquivo/texto/pai originais. Depois de erro incerto,
Verificar faz somente GET; Repetir envio original só fica disponível após essa consulta.
Novo rascunho ou nova seleção não substituem o envio pendente. Confirmação não apaga
o rascunho que divergir do original. Remover/trocar antes do envio não grava arquivo.
Comentários já enviados não oferecem edição/substituição de imagem nesta entrega.

Cada upload válido executa manutenção limitada a dez reservas com mais de 24 horas.
`ComentarioMidiaService.reconciliar()` pode também ser chamado por operação interna
explicitamente autorizada; não há cron ou endpoint público de manutenção.
Antes de liberar bytes, a transação RTDB verifica se ainda existe referência válida.
Se não existe comentário, grava tombstone que impede uma gravação tardia; só depois
do ACK o SQL zera os bytes. Erro/timeout conserva os bytes para reconciliação posterior.
A linha sem bytes conserva ID/hash para impedir reutilização da intenção.
Referências válidas não são apagadas, mesmo se a remoção do pai bloquear sua leitura.
Isso pode conservar bytes de respostas até a remoção do próprio comentário/post.

Exclusão/moderação bloqueia download imediatamente pela autorização; liberação física
é posterior, conforme reconciliação. Sem novos uploads ou operação de manutenção,
reservas antigas permanecem retidas. Não se promete apagamento físico em backups.

## Validação e ambiente local

Evidências ficam em `.hermes-local/correcoes-reconciliadas-20261126/block6/` no workspace.
Testes novos usam PostgreSQL descartável19841 e SDK RTDB em18924 com namespace próprio.
Falhas de constraint SQL e atraso de ACK são injeções identificadas, apenas no teste.
O laboratório integrado usa schema `block6_laboratorio`, namespace `demo-block6-lab`,
API19026/UI15026, contas sintéticas e classes/bundle congelados. Seu `--serve` usa
`ddl-auto=validate` e nunca semeia. `--seed` falha se o schema já existir.
Browser/QA pertencem ao Hermes e revisão independente ao Claude; esta documentação
não substitui esses gates nem autoriza migração ativa/deploy.
