# Guia de uso do Expansor

Um teclado Android completo (português + inglês, com corretor e sugestões) em que você cadastra
**comandos** como `/bomdia` que viram textos longos, com variáveis que o teclado pergunta na hora.

---

## 1. O teclado

### Digitar
- Toque nas letras. O teclado já começa com maiúscula no início da frase e depois de ponto final
  (configurável).
- **Shift** (`⇧`): um toque deixa a próxima letra maiúscula; **dois toques** ligam o caps lock;
  mais um toque desliga.
- **Backspace** (`⌫`): apaga um caractere; segurando, apaga continuamente; na linha de símbolos
  existe a mesma tecla à direita.
- **Espaço**: insere espaço. **Toque duplo** troca o espaço por ponto final + espaço.
  **Toque longo** alterna entre português e inglês (o rótulo `PT · EN` na barra mostra a ordem).
  **Arrastar para os lados** move o cursor.
- **Enter** (`⏎`): quebra linha. Em campos de busca/conclusão, ele vira "Buscar", "Enviar", "OK"…
  conforme o aplicativo pedir.
- **Acentuação**: toque longo em `a`, `e`, `i`, `o`, `u`, `c`, `n`, `s`, `y` abre a lista de
  variantes; arraste até a letra desejada e solte. Com shift ativo, as variantes saem maiúsculas.

### Números e símbolos
- `?123` (canto inferior esquerdo) abre a primeira página de números/símbolos.
- `=\<` abre a segunda página (matemática, moedas, colchetes, marcas).
- `?123` na segunda página volta para a primeira; `ABC` volta para as letras.
- `1234` abre o teclado numérico puro; `0` e as setas `<` `>` continuam disponíveis.
- Em campos numéricos (telefone, valor, data), o teclado já abre no modo numérico.

### Emojis
- O botão `😊` na barra inferior abre o seletor, com categorias, busca por nome em português ou
  inglês, recentes e tons de pele (toque longo em emojis que aceitam tom).

### Corretor e sugestões
- A barra acima do teclado mostra até 3 sugestões. Toque para aceitar.
- A **autocorreção** entra quando você termina a palavra (espaço, pontuação ou enter). Ela nunca
  corrige uma palavra que o dicionário conhece, nomes próprios, CAIXA ALTA, e-mails, sites ou
  comandos.
- Acabou de ser corrigido e não gostou? Toque em **Desfazer** na barra ou simplesmente apague: o
  teclado devolve o que você digitou.
- Uma palavra nova (nome, marca, gíria) pode ir para o **dicionário pessoal** no app: a partir daí
  ela nunca é corrigida.
- **Ensinar pelo teclado**: quando o teclado corrige (ou sugere trocar) uma palavra que é sua,
  toque no primeiro chip — o que traz exatamente o que você digitou. Isso mantém a palavra e a
  guarda no dicionário pessoal, sem você ter de abrir o app. (Nunca acontece em campo de senha.)
- Se você desligar as sugestões em Configurações, a barra volta a aparecer só quando há uma
  decisão a tomar: confirmar um comando ou desfazer uma correção.

### Nível de autocorreção
Em **Configurações → Autocorreção**:
- **Desligada**: só sugere, nunca troca.
- **Moderada** (padrão): corrige erros claros e restaura acentos (`nao → não`).
- **Agressiva**: também corrige erros de digitação prováveis e palavras a duas letras de distância.

### Toolbar (a fileira de ícones)
| Ícone | O que faz |
|---|---|
| grade | abre o painel de comandos para usar sem digitar |
| marca do Expansor | abre o aplicativo de gestão |
| engrenagem | abre as configurações |
| prancheta | área de transferência (itens copiados enquanto o teclado esteve aberto) |
| microfone | digitação por voz (se o aparelho tiver um teclado de voz instalado) |

---

## 2. Comandos (a parte principal)

### Criar um comando
1. Abra o Expansor pelo ícone.
2. **Comandos → +**.
3. Preencha:
   - **Comando**: `bomdia` (é o que você digita depois da barra; sem espaços, sem acento).
   - **Nome**: "Bom dia" (aparece nas listas).
   - **Texto**: `Bom dia, {{nome}}! Tudo bem?`
4. Salve.

### Usar um comando
1. Em qualquer aplicativo, digite `/bomdia`.
2. Acima do teclado aparece **Expandir /bomdia**. Toque.
3. Se o texto tiver variáveis, o teclado mostra o formulário (veja abaixo).
4. O comando é substituído pelo texto, o cursor fica no fim e você continua digitando.

### Cancelar
Não toque em **Expandir**: o `/bomdia` continua no campo como texto normal. Se já tocou e o
formulário abriu, toque em **Cancelar** — nada é alterado.

### Comando que não precisa de confirmação
Em **Configurações → Comandos → Ativação**, escolha **Automática**: ao digitar o comando completo e
um espaço (ou pontuação/enter), ele é substituído na hora. O padrão é **Confirmar**.

### Comandos parecidos
`/bom` e `/bomdia` podem coexistir. Enquanto você digita, o teclado mostra a sugestão do comando
**completo** que corresponde ao que está escrito; ele nunca substitui antes de você confirmar, e
nunca "adivinha" que `/bom` era `/bomdia`.

### Favoritos e acesso rápido
Marque comandos com a estrela. Quando não há nada para sugerir, os favoritos aparecem na barra
acima do teclado; e o painel de comandos (ícone de grade) lista todos com busca.

---

## 3. Variáveis

Dentro do texto de um comando, escreva `{{nome}}` para pedir um valor na hora de usar.

```
Comando: /orcamento
Texto:   Olá, {{cliente}}! O orçamento para {{servico}} ficou em R$ {{valor}}. Aguardo seu retorno.
```

Ao expandir, o teclado mostra os três campos acima das teclas:

- toque no campo desejado (ou use as setas) para escrever;
- **Enter** avança para o próximo campo;
- **Inserir texto** confirma; **Cancelar** aborta sem tocar no texto do aplicativo.

O que você digita nos campos **não** vai para o aplicativo de destino enquanto você não confirma.

### Valor padrão
`{{nome=Henrique}}` já vem preenchido; se você não mudar, o valor é usado.

### Variáveis automáticas (não perguntam nada)
| Variável | Resultado (exemplo) |
|---|---|
| `{{data}}` | 10/03/2026 |
| `{{hora}}` | 14:35 |
| `{{data_hora}}` | 10/03/2026 14:35 |
| `{{ano}}` | 2026 |
| `{{dia_semana}}` | Terça-feira |
| `{{saudacao}}` | Bom dia / Boa tarde / Boa noite |

A mesma variável pode aparecer várias vezes no texto: todas são substituídas.

### Dicas do editor
No app, o editor de texto tem botões para inserir variáveis sem digitar as chaves, e uma
pré-visualização que mostra o resultado final. O botão **Testar** mostra como o texto ficaria, sem
enviar nada a ninguém.

---

## 4. Configurações do teclado

| Seção | O que muda |
|---|---|
| Aparência | tema (claro/escuro/sistema), paleta de destaque, altura (5 níveis), linha de números, bordas, pré-visualização da tecla, barra de sugestões, toolbar |
| Feedback | vibração (com 4 intensidades), som das teclas |
| Comportamento | ponto por toque duplo no espaço, mover cursor pelo espaço, maiúscula automática, espaçamento inteligente |
| Idioma | português/inglês, sugestões bilíngues |
| Sugestões e correção | ligar/desligar sugestões, previsão da próxima palavra, autocorreção e nível, corretor do sistema (opcional) |
| Comandos | prefixo (padrão `/`), modo de ativação, sugestões de comando, botão de comandos |
| Emojis e clipboard | ligar/desligar, limite de recentes |
| Voz | exibir o botão de voz na toolbar |
| Dados | exportar/importar backup, dicionário pessoal |

---

## 5. Backup

**Expansor → Backup → Exportar**: gera um arquivo `.json` com comandos, textos, variáveis,
configurações e dicionário pessoal, salvo onde você escolher (o seletor de arquivos do Android).
Nada é enviado para a nuvem.

**Importar** aceita **Mesclar** (adiciona o que não existe) ou **Substituir** (troca tudo). O
arquivo é validado; comandos duplicados são ignorados e o app informa quantos foram aproveitados.

---

## 6. Privacidade em uma frase

O Expansor não tem permissão de internet, não guarda histórico de digitação, não registra o que
você escreve em log e desliga sugestões/correção/expansão em campos de senha. Os detalhes estão em
`docs/PRIVACY.md`.

---

## 7. Problemas comuns

| Sintoma | Causa provável / solução |
|---|---|
| O teclado não aparece | ele não está selecionado: abra o app → **Escolher teclado** |
| Voltou sozinho para o teclado antigo | o Android volta ao anterior quando o app do teclado é desinstalado/atualizado por `adb`; reabra o app e selecione de novo |
| Sugestões não aparecem | campo protegido (senha), campo numérico, ou "Sugestões" desligadas nas configurações |
| O comando não expande ao tocar em Expandir | o cursor foi movido depois de digitar o comando; o teclado se recusa a apagar texto em posição incerta — digite o comando de novo |
| Corretor "dono" de uma palavra estranha | adicione a palavra ao dicionário pessoal |
| Acento não aparece no toque longo | mantenha o dedo parado ~0,4 s e arraste até a variante |
