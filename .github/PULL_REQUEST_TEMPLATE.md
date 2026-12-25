## O que muda

<!-- Uma ou duas frases. O "por que" está na Issue. -->

Fecha #

## Tipo

- [ ] Correção de bug
- [ ] Recurso novo
- [ ] Refatoração (sem mudança de comportamento)
- [ ] Documentação
- [ ] Build / dependências

## Verificação

- [ ] `./gradlew testDebugUnitTest` — 0 falhas, contagem não caiu (252 testes)
- [ ] `./gradlew compileDebugAndroidTestKotlin`
- [ ] `./gradlew assembleDebug`
- [ ] `ANDROID_SERIAL=emulator-5554 ./gradlew connectedDebugAndroidTest` (22 testes no emulador) — **obrigatório se tocou manifesto, serviço, activity, recursos ou regra de digitação**
- [ ] `./gradlew assembleRelease` (se mudou manifesto, recurso, dependência ou R8 — o release quebra onde o debug não quebra)
- [ ] Regra de arquitetura respeitada: `core/` continua sem UI nem Compose
- [ ] Nenhum identificador de dado persistido foi trocado (`AGENTS.md` §4)

## Documentação

- [ ] Documento vivo atualizado (`AGENTS.md` §8) — qual:
- [ ] `docs/BUGS.md` atualizado (bug novo, corrigido ou fechado)
- [ ] Nenhum documento histórico foi editado (só documentos `ESTADO: VIVO`)

## Risco

<!-- O que pode quebrar em produção e não aparece nos testes. "Nenhum" é resposta válida. -->

## Fora de escopo encontrado

<!-- Bug ou dívida vista de passagem: abrir Issue, listar o número aqui. Não corrigir neste PR. -->

---

🤖 Generated with [Claude Code](https://claude.com/claude-code)
