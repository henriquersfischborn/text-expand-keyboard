---
name: Tarefa
about: Trabalho planejado que não é correção de bug (recurso, refatoração, documentação)
title: "[Tarefa] "
labels: tarefa
---

## Objetivo

<!-- O resultado que se quer, não o passo a passo. -->

## Por que

<!-- O problema que resolve. Se for "porque parece melhor", provavelmente não é tarefa. -->

## Escopo

**Entra:**

**Não entra:**

## Área afetada

- [ ] `core/` (regra pura — precisa de teste de JVM)
- [ ] `ime/` (teclado)
- [ ] `ui/` (app de gestão)
- [ ] Persistência (atenção: compatibilidade de dados, `AGENTS.md` §4)
- [ ] Build, dependências, manifesto
- [ ] Documentação apenas

## Como saber que terminou

- [ ] Comportamento descrito, verificável
- [ ] Teste que cobre (ou justificativa de por que não dá)
- [ ] Documentação afetada atualizada (`AGENTS.md` §8)
- [ ] `./gradlew testDebugUnitTest` verde, contagem de testes não caiu

## Risco de quebrar dados do usuário

- [ ] Não toca formato persistido
- [ ] Toca: descreva a migração e como o dado antigo continua legível

## Notas

<!-- Pesquisa, links, restrições. Se isso virar trabalho futuro, abra outra Issue. -->
