# Materiais de aula — entrega local BLOCO7

Upload PDF até **10 MiB (10.485.760 bytes)** e MP4 até **32 MiB (33.554.432 bytes)**, inclusive no limite. Nenhum blob PDF/vídeo é armazenado em PostgreSQL. O link existente da aula guarda a referência; os bytes e as reservas ficam em filesystem privado. Não há migração SQL nova: o mapeamento e as colunas anteriores continuam iguais.

## Configuração obrigatória e quotas propostas

`hipatec.uploads.diretorio` não tem diretório padrão. Deve apontar para diretório existente dedicado ao banco/namespace, privado 0700, fora de qualquer webroot e dos diretórios de imagens públicas. No lab7: `/home/rosa/.hermes/cache/scratch/hipatec-block7/private-materials`. Deve permanecer no mesmo disco durável após reiniciar a API. Não usar `/tmp`, disco de container sem volume persistente ou diretório servido por HTTP.

| Propriedade | Padrão local proposto |
| --- | ---: |
| `hipatec.uploads.quota-curso-bytes` | 134217728 (128 MiB) |
| `hipatec.uploads.quota-autora-bytes` | 268435456 (256 MiB) |
| `hipatec.uploads.quota-total-bytes` | 1073741824 (1 GiB) |

As quotas incluem reservas, uploads sem vínculo e arquivos substituídos até conciliação. Uma substituição precisa de espaço para antigo e novo. Diminuir quota não apaga arquivos: bloqueia novas reservas. O contador de taxa existente permite 20 tentativas por autora/15 minutos por instância; o lab é de uma instância. Quotas são serializadas por lock de arquivo compartilhado e lock JVM. Não escalar para hosts/filesystems sem semântica de locks POSIX equivalente.

## Fluxo e contrato HTTP

1. A autora cria o curso e abre seu editor. Seleciona PDF/MP4 e envia. O conteúdo anterior permanece salvo.
2. `POST /material-upload?curso=ID&versao=V&intencao=UUID&tipo=PDF|VIDEO&sha256=HASH`, exatamente uma parte `arquivo`. CSRF em header obrigatório. CORS, sessão, autoria, versão e taxa precedem parsing/escrita de upload. Servlet dedicado limita parte a32MiB e request a33MiB; o dispatcher original continua5MiB/6MiB para post/avatar/capa/comment. PDF é limitado adicionalmente a10MiB.
3. A resposta retorna referência gerada, SHA256, tamanho e versão. `GET /material-upload?curso=ID&intencao=UUID` faz readback autoral. Retry usa mesma intenção, hash, versão e tipo; alteração conflita. Resultado incerto conserva File e intenção enquanto o editor está aberto.
4. Salvar curso vincula a referência sob lock/versionamento existentes. O backend verifica curso/autora/versão e presença durável. Referência upload de outro curso é recusada. Renomear/reordenar referência já vinculada preserva progresso; mudar material usa a invalidação de progresso existente.
5. Remover/substituir vale no salvamento. Não remove bytes no caminho de erro/timeout. Fechar/recarregar antes de salvar não publica o material preparado; rascunhos/File em memória precisam ser refeitos após recarga. O curso salvo anterior continua disponível. Depois de salvar, recarga/nova sessão recupera referência e arquivo.
6. `GET`/`HEAD /cursos/{id}/aulas/{aulaId}/material` revalida sessão, conta, matrícula e publicação a cada request. Autora usa a gestão; não há exceção administrativa. Streaming com descritor aberto sem seguir symlinks, Range único bounded206 e inválido416, inclusive HEAD; não suporta múltiplos ranges. Cache privado/no-store, nosniff, MIME e Content-Disposition definidos pelo servidor.

## Durabilidade e conciliação

Nomes derivam no servidor da autora/curso/intenção, nunca do filename. Reserva é gravada/forçada, renomeada atomicamente e diretório sincronizado; depois `.part` é forçado, renomeado para `.blob` e diretório sincronizado. Diretório0700, SecureDirectoryStream, NOFOLLOW_LINKS, identificação do inode da raiz e descritores relativos evitam redirecionamento por symlink/troca concorrente. Arquivos incompletos continuam reservados; mesma intenção relê hash e retoma. Root substituída durante a vida do serviço falha fechada.

Não existe transação distribuída FS/SQL. Upload durável antecede vínculo SQL. Falha SQL não apaga o upload. Curso e edição otimista continuam sendo a verdade do vínculo. Antes de repetir edição incerta, conferir versão salva; o editor mantém os campos e oferece conciliação. Corrupção de reserva/arquivo falha fechada e requer diagnóstico, nunca exclusão automática especulativa.

Conciliação **explícita**, sem cron: POST no mesmo endpoint com `acao=conciliar`, curso/versão e CSRF. Somente autora. Sob lock SQL do curso, consulta referências atuais; no máximo10 reservas com mais de24h sem referência são marcadas com tombstone durável antes de remover bytes. Tombstone impede reanexação ou replay tardio. Falha de consulta não remove nada. Metadados/tombstones são conservados; arquivos da biblioteca legada nunca são apagados. Backup consistente deve incluir banco, diretório privado, biblioteca legada e reservas/tombstones.

## Conteúdo suportado e referências

PDF usa Apache PDFBox3.0.7 (Apache2.0), leitura estrutural,1–2000 páginas; recusa criptografia, formulários, JavaScript, ações externas, anexos e links ativos. Não é antivírus nem garantia de segurança de todos os leitores PDF. A mesma validação é aplicada à leitura de PDF da biblioteca legada sem alterar seus bytes. Referência técnica: https://pdfbox.apache.org/3.0/migration.html .

MP4: contêiner ISO-BMFF completo não fragmentado, marcas isom/iso2/mp41/mp42/avc1, estruturas/trilhas e caixas bounded, sample entries H.264(avc1) e AAC(mp4a), dados internos. Não aceita referências de dados externas. Sem transcodificação. Validação de contêiner não garante decodificação de todo fluxo H.264/AAC; incompatibilidade do navegador aparece no viewer e não confirma estudo automaticamente. Fixtures PDF/MP4 são locais, reais e têm hashes no relatório.

`material:nome.mp4` permanece suportado na biblioteca privada por curso (`hipatec.materiais.diretorio`). Vídeo também aceita referência HTTPS lexicalmente segura (reuso de VagaUrl), entregue somente a quem pode ler a aula, aberta em nova aba/noopener/noreferrer e nunca buscada pelo backend. A matrícula protege **a entrega do link**, não o recurso externo: conteúdo restrito exige autenticação própria no provedor. URL pública não equivale à entrega privada deste upload. URLs legadas permanecem preservadas.

## Produção BLOCKED

Estes padrões são quotas locais conservadoras, não capacidade gratuita de produção comprovada. Infra persistente, backup/restauração, banda, capacidade, concorrência operacional e custo gratuito ainda não homologados. Nenhum serviço pago, chave, Neon, transcode ou entrega pública foi criado. Não ativar na prévia humana nem produção com este relatório. Claude revisa independentemente; Hermes faz QA de browser/3viewports e o aceite visual é separado.


## BLOCO7-FIX: biblioteca existente, novos uploads e recuperação

A biblioteca `material:nome.pdf` já existente mantém a política de leitura anterior:
assinatura PDF, limite de 10 MiB, MIME, caminho seguro e autorização em cada
GET/HEAD/Range. Não se aplica retroativamente a varredura de conteúdo ativo;
PDFs legados com hiperlinks ou formulários continuam legíveis. Isso não certifica
esses documentos como novos uploads validados.

Novos uploads (origem Upload local na UI, referência `material:u<hash>.pdf`)
continuam sujeitos ao parser e à rejeição de scripts, URI, Launch, formulários e
anexos antes da reserva. `/S` é interpretado como subtipo de ação somente em
dicionários de ação: A, AA, OpenAction, Next de ação ou Type Action. GoTo interno
é aceito; Transparency, tags de estrutura e PageLabels não são ações.

507 é recusa definitiva por cota: remover ou substituir seleção não perde o
rascunho nem o material anterior. 500, 503 e timeout não provam recusa: a autora
pode conferir a mesma intenção/arquivo, ou confirmar **Abandonar seleção sem
vincular**. O abandono só limpa a seleção local; não altera o curso, não apaga
arquivos nem libera reservas. Um envio tardio pode ocupar bytes e será conciliado
apenas se não tiver referência salva. Uma nova seleção recebe outra intenção;
repetir intenção com hash diferente continua retornando 409.

**Liberar espaço não usado** está no editor, inclusive em aula de texto. A chamada
é autorizada para a autora e versão corrente; confere referências sob lock do
curso, preserva as referenciadas e exige 24 horas desde a reserva. Remove no máximo
10 por chamada e retorna bytes ainda reservados no curso (incluindo salvos).
Tombstones já concluídos não consomem os lotes seguintes. Erro na conferência não
anuncia liberação nem bloqueia o rascunho. Não há cron. Um upload validado ainda não
salvo também pode expirar após 24 horas: se conciliado, bind recusa o tombstone e
a autora precisa selecionar/enviar novamente; nenhum curso salvo é sobrescrito.

## Limites atuais de memória e concorrência (não é dimensionamento de produção)

O servlet materializa até 32 MiB por arquivo com readNBytes. Multipart usa arquivo
temporário (threshold zero), mas a leitura, hash, cópias de arrays e PDFBox podem
ocupar múltiplos do tamanho do arquivo; status/retry também lê até 32 MiB para
conferir hash. Downloads legados carregam até 10/32 MiB no heap; uploads gerenciados
usam descritor aberto. Um PDF de 32 MiB pode chegar ao temporário antes do 413 de
negócio de 10 MiB. O parser dedicado limita arquivo/request a 32/33 MiB; os demais
continuam em 5/6 MiB.

O parser PDF roda com transação e lock da linha do curso abertos. Operações no
storage são serializadas por mutex JVM e file lock, incluindo leitura de reservas;
o custo da varredura cresce com reservas/tombstones, embora só dez arquivos sejam
recolhidos por chamada. Autoria, versão e taxa (20 tentativas/15 min) limitam acesso,
mas não substituem um limite global de concorrência. O heap de execução e a
concorrência segura de produção ainda precisam ser medidos com PDFs reais e
requisições simultâneas: não existe garantia de que 32 MiB de heap bastem, nem
capacidade de produção aprovada por estes testes. Não houve refatoração do storage.

`MaterialUploadHttpTests` é parte do `test` padrão do Gradle: exige PostgreSQL local
descartável via HIPATEC_TEST_POSTGRES_JDBC_URL, schema exclusivo `block7_http_<uuid>`,
filesystem temporário próprio e usa sockets HTTP reais. Falta de ambiente falha,
não pula. Reutiliza as migrações e fixtures da suíte; nenhum DDL vai ao schema de
laboratório ativo. As sondas Python anteriores permanecem evidência adicional.
