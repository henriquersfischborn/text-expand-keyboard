package com.expansor.keyboard

import android.app.Application

/**
 * Ponto de entrada do aplicativo.
 *
 * O teclado e a interface de gestão compartilham um único processo, então o [ContainerDoApp] é o
 * lugar único onde os repositórios vivem: o serviço de IME e as telas em Compose leem os mesmos
 * caches em memória em vez de cada um reabrir os arquivos de armazenamento.
 */
class AplicativoExpansor : Application() {

    lateinit var container: ContainerDoApp
        private set

    override fun onCreate() {
        super.onCreate()
        container = ContainerDoApp(this)
    }
}
