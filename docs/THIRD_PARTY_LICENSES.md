# Licenças de terceiros — Expansor

O Expansor é distribuído com código próprio (Kotlin, desenhado para este projeto) e com os
componentes de terceiros listados abaixo. Nenhum código-fonte de teclado existente foi copiado;
o que veio de fora são **bibliotecas de plataforma** e **dados linguísticos/gráficos** com
licença permissiva, atribuídos neste documento.

> Se o APK for redistribuído, este arquivo deve acompanhá-lo (e é o motivo de ele estar em
> `docs/`, versionado junto com o código).

---

## 1. Dados embarcados nos assets

### 1.1 FrequencyWords — listas de frequência (OpenSubtitles 2018)

Usado em `assets/lexicon/pt_br.txt` e `assets/lexicon/en.txt` (46 000 palavras por idioma, com
frequência), e na base dos bigramas.

```
FrequencyWords (OpenSubtitles 2018 word frequency lists)
  Copyright (c) 2016 Hermit Dave — MIT License

  Permission is hereby granted, free of charge, to any person obtaining a copy of
  this software and associated documentation files (the "Software"), to deal in
  the Software without restriction, including without limitation the rights to
  use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of
  the Software, and to permit persons to whom the Software is furnished to do so,
  subject to the following conditions:

  The above copyright notice and this permission notice shall be included in all
  copies or substantial portions of the Software.

  THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
  IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
  FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
  COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER
  IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN
  CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.

  Os dados de frequência derivam do corpus OpenSubtitles 2018, distribuído sob
  Creative Commons Attribution-ShareAlike 4.0 International (CC BY-SA 4.0)
  https://creativecommons.org/licenses/by-sa/4.0/

  Fonte: https://github.com/hermitdave/FrequencyWords
```

**Observação de share-alike:** o Expansor distribui uma **lista derivada de palavras e
frequências** (não o corpus original, que não é redistribuído). A atribuição acima, junto com a
indicação da licença CC BY-SA 4.0 sobre os dados derivados, cumpre a exigência de atribuição.
Quem redistribuir os assets do Expansor deve manter esta seção.

### 1.2 Dicionários do AOSP LatinIME

Usados para enriquecer o vocabulário (flexões, contrações, nomes próprios) em pt-BR e inglês.

```
Android Open Source Project — LatinIME dictionaries
  Copyright (C) 2008 The Android Open Source Project
  Licensed under the Apache License, Version 2.0
  https://www.apache.org/licenses/LICENSE-2.0
  Fonte: https://android.googlesource.com/platform/packages/inputmethods/LatinIME/
```

### 1.3 Tatoeba — bigramas de próxima palavra

```
Tatoeba sentence corpus — Creative Commons Attribution 2.0 France (CC BY 2.0 FR)
  https://creativecommons.org/licenses/by/2.0/fr/
  Fonte: https://tatoeba.org/
```

As tabelas `pt_br_bigrams.txt` e `en_bigrams.txt` são contagens agregadas de pares de palavras
extraídas das sentenças; nenhuma sentença é distribuída.

### 1.3.1 OPUS OpenSubtitles — contexto das palavras ambíguas

```
OPUS — OpenSubtitles v2018, texto monolíngue em português
  https://opus.nlpl.eu/OpenSubtitles-v2018.php
  Mirror de download: https://object.pouta.csc.fi/OPUS-OpenSubtitles/v2018/mono/pt.txt.gz
  Licença do corpus: CC BY-SA 4.0 (subtitles), conforme distribuído pelo OPUS
```

O arquivo `assets/lexicon/pt_br_context.txt` contém **apenas contagens agregadas**
(`palavra anterior`, `variante`, `número de ocorrências`) medidas em 644 milhões de tokens desse
corpus por `tools/build-context.ps1`. Nenhuma linha de legenda, nem trecho de frase, é
distribuída — o que sai do corpus é a estatística, e ela é derivada (transformação), não uma
cópia. O corpus em si não é versionado: fica em `tools/data-src` (git-ignored).

### 1.4 Sequências de emoji — Unicode

O catálogo `assets/emoji/emojis.json` contém **sequências de emoji** (code points) definidas pelo
padrão Unicode, validadas contra `emoji-test.txt`. Os nomes, palavras-chave, categorias e a
ordem são **originais do Expansor**.

```
Unicode Terms of Use — https://www.unicode.org/terms_of_use.html
  Copyright © 1991-2024 Unicode, Inc. All rights reserved.
```

A renderização dos glifos é feita pela fonte de emoji do próprio aparelho; o Expansor não
embarca nem redistribui nenhuma fonte ou conjunto de imagens de emoji.

### 1.5 Ícones e desenhos

Todos os ícones do teclado (engrenagem, globo, área de transferência, grade, seta de enviar, teclado
numérico) e o ícone do app são **traçados vetoriais originais**, escritos para este projeto em
`res/drawable/*.xml` e em `ime/keyboard/DesenhosDeIcones.kt`. Nenhum asset de Gboard,
Samsung Keyboard, SwiftKey ou de qualquer teclado comercial foi usado.

O tema visual foi **reproduzido a partir de capturas de tela do próprio teclado anterior do
usuário** (layout, proporções e paleta), que é trabalho do próprio usuário — não há cópia de
arte de terceiros.

---

## 2. Bibliotecas de código (todas Apache 2.0, MIT ou equivalente)

Todas as dependências abaixo são bibliotecas de plataforma do AndroidX/JetBrains, distribuídas
sob **Apache License 2.0**. Nenhuma delas envia dados para fora do aparelho.

| Componente | Versão | Licença | Uso |
|---|---|---|---|
| `androidx.core:core-ktx` | 1.15.0 | Apache 2.0 | base AndroidX |
| `androidx.appcompat:appcompat` | 1.7.0 | Apache 2.0 | Activity/temas |
| `androidx.recyclerview:recyclerview` | 1.3.2 | Apache 2.0 | listas do app |
| `androidx.customview:customview` | 1.1.0 | Apache 2.0 | `ExploreByTouchHelper` |
| `androidx.activity:activity-compose` | 1.9.3 | Apache 2.0 | app administrativo |
| `androidx.lifecycle:*` | 2.8.7 | Apache 2.0 | ViewModels/estado |
| `androidx.datastore:datastore-preferences` | 1.1.1 | Apache 2.0 | preferências |
| `androidx.compose:compose-bom` | 2024.12.01 | Apache 2.0 | UI Compose |
| `androidx.compose.material3:material3` | 1.3.1 (BOM) | Apache 2.0 | UI Material 3 |
| `androidx.compose.material:material-icons-core` | 1.7.x (BOM) | Apache 2.0 | ícones do app |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` | 1.9.0 | Apache 2.0 | concorrência |
| `org.jetbrains.kotlinx:kotlinx-serialization-json` | 1.7.3 | Apache 2.0 | JSON de comandos/backup |
| Kotlin stdlib | 2.0.21 | Apache 2.0 | linguagem |
| Android Gradle Plugin / Gradle | 8.7.3 / 8.11.1 | Apache 2.0 | build (não vai no APK) |

### Dependências apenas de teste (não entram no APK de produção)

| Componente | Versão | Licença |
|---|---|---|
| `junit:junit` | 4.13.2 | Eclipse Public License 1.0 |
| `kotlinx-coroutines-test` | 1.9.0 | Apache 2.0 |
| `androidx.test.ext:junit` | 1.2.1 | Apache 2.0 |
| `androidx.test:core` / `runner` / `rules` | 1.6.1 / 1.6.2 / 1.6.1 | Apache 2.0 |
| `androidx.test.uiautomator:uiautomator` | 2.3.0 | Apache 2.0 |
| `androidx.test.espresso:espresso-core` | 3.6.1 | Apache 2.0 |

---

## 3. Texto da Apache License, Version 2.0

O texto completo está em <https://www.apache.org/licenses/LICENSE-2.0>. Resumo exigido pela
própria licença para redistribuição:

```
Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
```

---

## 4. O que **não** está no produto

Para deixar explícito, porque é o ponto mais sensível de um teclado:

* nenhum código-fonte, biblioteca, dicionário, tema, som ou ícone do **Gboard**, SwiftKey,
  Samsung Keyboard, HeliBoard, FlorisBoard ou AnySoftKeyboard;
* nenhuma biblioteca de terceiros que faça telemetria, analytics, crash reporting ou anúncios;
* nenhuma dependência de **Google Play Services**, de ML Kit ou de qualquer SDK que exija
  `INTERNET` — o app não declara essa permissão;
* nenhuma fonte de texto embarcada (usa-se a fonte do sistema).
