# Progresso / checklist de entrega

Documento de trabalho do coordenador, mantido até a entrega. Tudo aqui está concluído ou
justificado com o motivo de não estar.

## Validado no ambiente

- [x] JDK 17 (Temurin), Android SDK plataforma 35, build-tools 34/35, Gradle 8.11.1 local + wrapper.
- [x] Emulador API 35 (google_apis, x86_64, 1080×2340, 420 dpi) — `ExpansorTest`, headless.
- [x] `./gradlew.bat :app:assembleDebug` e `:app:assembleRelease` compilam (release: 2,63 MiB).
- [x] IME registrado, habilitado e selecionado via `adb shell ime enable|set`.
      Só `BIND_INPUT_METHOD`, nenhuma acessibilidade.
- [x] APK final instalado (debug e release), teclado selecionado, digitação verificada de ponta a
      ponta por 14 testes instrumentados.
- [x] Expansão de comando verificada em app de terceiros (app Configurações do sistema) e na
      Activity de teste.
- [x] Nós de acessibilidade por tecla verificados por instrumentação (44 nós, ver
      `docs/ACCESSIBILITY_VALIDATION.md`).

## Integrações (o marcador `WIRING_PENDING` não existe mais no código)

- [x] `FabricasDeMotores` → `ProvedorDeSugestoesDoMotor`, `MotorDeAutocorrecaoPorPolitica`,
      `ProvedorDeCorretorDoSistema`.
- [x] `TecladoExpansor.criarPainelDeEmoji` → `VistaDoPainelDeEmoji`; `ContainerDoApp.repositorioDeEmoji`.
- [x] `AtividadePrincipal` com as constantes `EXTRA_TELA_*`.

## Pendências de conteúdo

- [x] `values-en/strings_keys.xml` (espelho em inglês).
- [x] Documentação: README + `docs/*` (ARCHITECTURE, RESEARCH, KEYBOARD_DESIGN, AUTOCORRECTION,
      PRIVACY, TEST_REPORT, AUDIT_REPORT, PERFORMANCE, ACCESSIBILITY_VALIDATION, INSTALLATION,
      USER_GUIDE, THIRD_PARTY_LICENSES).
- [x] Testes instrumentados (UiAutomator) + roteiro de validação no Moto G47.
- [x] Auditoria final (agente independente) e ciclo de correções — ver `docs/AUDIT_REPORT.md`.
- [ ] Validação no aparelho físico (Moto G47): depende do aparelho; roteiro em `TEST_REPORT.md` §6.

## Decisões arquiteturais (resumo)

1. IME nativo em Kotlin, do zero, sem NDK e sem acessibilidade.
2. Uma única `View` desenhada com `Canvas` (`VistaDoTeclado`), com `ExploreByTouchHelper`
   publicando um nó virtual por tecla — inclusive os itens do popup de acentos.
3. Palavra em composição espelhada no `MotorDeDigitacao`, autocorreção decidida no commit da palavra.
4. Léxico local (assets) + `SpellCheckerSession` como suplemento opcional.
5. Comandos em JSON atômico; configurações em DataStore; dicionário pessoal em JSON.
6. App administrativo em Compose/Material 3, navegação por estado (sem dependência extra).
7. Faixa de sugestões forçada quando há uma decisão pendente (comando/desfazer), mesmo com
   sugestões desligadas.

## Rodada de revisão independente (antes da entrega)

Quatro revisores leram o código em paralelo (acessibilidade, QA, qualidade, privacidade/
desempenho) e entregaram `docs/review/*.md`. Uma auditoria técnica independente fechou o ciclo
(`docs/AUDIT_REPORT.md`). O que mudou no código por causa disso:

- [x] Busca dos painéis (emoji, comandos) passou a ser digitável: as teclas ficam visíveis abaixo
      do painel e todo caractere vai para o `DestinoDeTextoDoPainel` (`TecladoExpansor.aplicarLayoutDoPainel`).
- [x] Espaçamento inteligente: sem espaço duplicado depois de pontuação, sem espaço no meio de
      e-mail/URL/decimal (`MotorDeDigitacao.espacoPressionado`, `RegrasDeTexto.pontuacaoContinuaSintaxe`).
- [x] Ativação automática de comando funciona (espaço, pontuação e enter).
- [x] Shift/caps redesenham os rótulos; o nó da tecla publica `isSelected`/`isChecked`.
- [x] Backspace contínuo não apaga um caractere a mais ao soltar (e tem limite de repetições).
- [x] Popup de acentos: `ACTION_LONG_CLICK` abre as variantes (todas alcançáveis) e a barra de
      espaço alterna idioma por ação de acessibilidade.
- [x] Escrita em disco atômica e ordenada (`ArquivosAtomicos` + revisão monotônica); carga inicial
      assíncrona, sem IO na thread principal.
- [x] A área de transferência só é lida quando o painel abre.
- [x] O corretor do sistema não é consultado em campo com `NO_PERSONALIZED_LEARNING`, e uma
      resposta atrasada não pinta sugestões em outro campo.
- [x] Painel de comandos não abre em campo sensível; chips de favorito não aparecem lá.
- [x] Back fecha o painel antes de esconder o teclado; o painel Ferramentas abre emoji e
      transferência de verdade.
- [x] 8 testes de regressão novos na JVM (`TesteDoMotorDeDigitacao`) + 2 testes de ponta a ponta
      (busca de emoji; popup de acentos lido pelo serviço de acessibilidade).
