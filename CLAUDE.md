# CLAUDE.md

As instruções deste repositório são **compartilhadas entre todos os agentes** e vivem em um único
lugar. Leia antes de qualquer tarefa:

> **→ [`AGENTS.md`](AGENTS.md)**

Ele contém, em ordem: o mapa de qual documentação consultar para cada tipo de tarefa (§2), as regras
de arquitetura invioláveis (§3), as regras de compatibilidade de dados (§4), o fluxo
GitHub Issues → branch → worktree (§5–6), a verificação obrigatória antes de concluir (§7), a
obrigação de atualizar a documentação afetada (§8), as regras de concorrência entre agentes (§9),
as convenções de código (§10) e o checklist final (§11).

Não duplique regras aqui. Se uma instrução precisa mudar, mude no `AGENTS.md` — duas cópias viram
duas verdades.

---

## Específico do Claude Code

- **Carregamento seletivo**: não leia `docs/**` inteiro. O mapa em `AGENTS.md` §2 diz qual arquivo
  abre para cada tipo de tarefa. `docs/research/**` e `docs/review/**` só quando a pergunta for
  histórica.
- **Estado do projeto**: o código é a fonte da verdade; `docs/BUGS.md` lista o que está aberto e o
  que já foi corrigido. Documentos marcados `ESTADO: HISTÓRICO` são fotografias e podem conter
  números desatualizados de propósito.
- **Verificação**: rodar `./gradlew testDebugUnitTest` (Windows: `./gradlew.bat`) antes de declarar
  qualquer tarefa concluída. O número de testes não pode diminuir.
- **Nunca commitar** `local.properties`, keystore (`*.jks`, `release-keystore.properties`) ou
  `tools/data-src/`.
- **Trabalho simultâneo** de vários agentes: cada um em seu `git worktree` (`AGENTS.md` §6 e §9).
  Não edite arquivos fora do seu escopo "para consertar rápido" — corrija no dono do arquivo.
