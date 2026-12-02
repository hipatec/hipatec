# Candidatura externa opcional — BLOCO5

`POST /vagas`, `PUT /vagas/{id}`, `GET /vagas` e `GET /vagas/{id}` transportam `url`.
A escrita continua exclusiva de mentora/admin autenticada; edição somente pela autora
(id **e** papel), sem exceção administrativa. CSRF continua obrigatório.

- `null`, ausência ou string vazia na escrita removem o link. PUT mantém a semântica
  existente de substituição do formulário, não é PATCH.
- String não vazia tem até 1000 unidades UTF-16, começa literalmente com `https://`
  e tem autoridade/host completos. A entrada é preservada, sem trim, reparo ou normalização.
- Aceitam-se nomes DNS ASCII com ao menos dois labels válidos, TLD alfabético,
  comprimento até 253 e labels até 63; IDN pode ser informado em punycode.
- A política é conservadora: **não aceita endereços IP**, públicos ou privados,
  IPv4/IPv6 nem suas representações alternativas (octal/hex/inteiro/abreviadas/mapeadas).
  Isso impede discrepâncias de interpretação entre URI Java e URL WHATWG/browser.
- Recusa sufixos localhost/local/localdomain/internal/intranet/lan/home/onion/test/invalid
  e home.arpa, host de label único, ponto terminal, credenciais e autoridade escapada.
- Recusa whitespace, controles Unicode/formatação, barra invertida e controles percent-encoded;
  escapes incompletos e caracteres ilegais também falham. Porta opcional canônica 1–65535.
  Caminho, query e fragmento são mantidos; `%20` no caminho é permitido.
- Validação é lexical. Não há DNS, fetch, teste de disponibilidade ou preview no servidor
  ou na UI. Um domínio público pode mudar de IP, redirecionar ou hospedar conteúdo nocivo:
  a regra não promete reputação, disponibilidade ou controle da navegação posterior.

Leitura: URL legada inválida/vazia retorna null sem apagar sua persistência ou bloquear detalhes.
Frontend revalida defensivamente e não cria âncora para URL inválida ou ausente.
A autora pode adicionar, substituir e remover no formulário; erro conserva o rascunho.
Textarea curta preserva quebras de linha coladas para rejeitá-las: input type=text remove
CR/LF e type=url também apara espaços antes da validação. Não há correção automática.

Detalhes mostram hostname, aviso de saída/nova aba e ação “Candidatar-se no site da empresa”,
com target=_blank e rel="noopener noreferrer". A Hipatec não envia dados pessoais, currículo
ou inscrição, nem confirma candidatura. HTTPS não é selo de legitimidade.

O modelo existente usa @Column(length=1000); nenhum mapping ou SQL foi alterado.
Teste HTTP aplica schema legado+migrações existentes+vaga-autoria em schema exclusivo
no PostgreSQL18 do BLOCO5, inicia Hibernate em ddl-auto=validate e verifica persistência JPA.
Não é comprovação do schema de produção.

Evidências da rodada: `.hermes-local/correcoes-reconciliadas-20261126/block5/` no workspace pai.
Revisão Claude e browser Hermes são gates separados; nenhum fechamento global é declarado.
