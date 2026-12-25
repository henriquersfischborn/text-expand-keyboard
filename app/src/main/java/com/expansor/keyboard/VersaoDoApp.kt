package com.expansor.keyboard

/**
 * Versão do APK que está rodando, num lugar só.
 *
 * O teclado mostra o número na barra de ferramentas e o aplicativo de gestão mostra o nome
 * completo nas configurações. Ler os dois do `BuildConfig` (gerado a partir de `versionName` em
 * `app/build.gradle.kts`) é o que faz o número na tela ser sempre o do APK instalado — uma
 * constante escrita à mão envelhece na primeira atualização e vira mentira.
 */
object VersaoDoApp {

    /** "1.0.2": o nome da versão sem o sufixo do build de depuração, que é o que cabe na barra. */
    val numero: String = BuildConfig.VERSION_NAME.substringBefore('-')

    /** "1.0.2-debug": nome completo, igual ao que o Android mostra em "Informações do app". */
    val nomeCompleto: String = BuildConfig.VERSION_NAME

    /** Código inteiro que o Android usa para ordenar atualizações; só é mostrado nas configurações. */
    val codigo: Int = BuildConfig.VERSION_CODE
}
