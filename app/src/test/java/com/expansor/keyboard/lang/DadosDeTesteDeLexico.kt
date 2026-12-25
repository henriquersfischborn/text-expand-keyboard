package com.expansor.keyboard.lang

import com.expansor.keyboard.core.lang.LexicoDeDicionario
import com.expansor.keyboard.core.lang.CarregadorDeLexico
import com.expansor.keyboard.core.model.Idioma

/**
 * Um substituto pequeno e escrito a mao para os assets reais.
 *
 * Testes unitarios na JVM nao conseguem abrir assets de APK, entao todo teste de lexico roda contra
 * estes dados. Eles sao montados pelo mesmo [CarregadorDeLexico] que o teclado usa, apenas com ~300
 * palavras em vez de 46 000, o que mantem as assercoes legiveis e a suite rapida.
 *
 * As frequencias imitam a distribuicao real o suficiente para que os testes de ordenacao signifiquem
 * algo: "voce" e "nao" estao na lista com suas frequencias reais (sem acento) de legenda, "você" e
 * "não" sao bem mais frequentes, e o vocabulario contem vizinhas proximas ("casa"/"cama"/"cara")
 * para que uma sugestao possa errar de forma observavel.
 */
internal object DadosDeTesteDeLexico {

    val LINHAS_PT: List<String> = """
        de 1000000
        que 950000
        não 900000
        o 880000
        a 870000
        e 860000
        você 800000
        eu 780000
        um 760000
        para 740000
        está 720000
        uma 700000
        os 680000
        no 660000
        se 640000
        na 620000
        por 600000
        mais 580000
        como 560000
        mas 540000
        foi 520000
        ele 500000
        ela 490000
        isso 480000
        ao 470000
        tem 460000
        vai 450000
        bem 440000
        muito 430000
        aqui 420000
        também 410000
        quando 400000
        porque 390000
        agora 380000
        vou 370000
        sou 360000
        tudo 350000
        então 340000
        nós 330000
        eles 320000
        elas 310000
        vocês 300000
        fazer 290000
        dizer 280000
        ver 270000
        ir 260000
        casa 600000
        café 250000
        coração 180000
        informação 150000
        cidade 140000
        trabalho 130000
        universidade 90000
        computador 80000
        telefone 70000
        criança 65000
        escola 60000
        família 55000
        música 50000
        água 45000
        comida 40000
        tempo 35000
        dinheiro 30000
        livro 25000
        palavra 20000
        noite 18000
        manhã 16000
        amanhã 15000
        português 14000
        inglês 13000
        brasileiro 12000
        brasil 11000
        ano 10000
        dia 9500
        mês 8500
        semana 8000
        hora 7500
        minuto 7000
        segundo 6500
        sei 30000
        gosto 26000
        quer 24000
        pode 22000
        deve 21000
        fala 20000
        fica 19000
        chega 17000
        volta 16500
        começa 16000
        termina 15500
        cama 30000
        cara 28000
        caça 12000
        cacau 8000
        informar 9000
        informação 145000
        informações 40000
        voce 45793
        nao 21232
        universidades 12000
        computadores 11000
        telefones 9000
        crianças 38000
        escolas 30000
        famílias 20000
        músicas 12000
        águas 6000
        comidas 7000
        tempos 8000
        dinheiros 500
        livros 15000
        palavras 16000
        noites 6000
        manhãs 4000
        amanhãs 500
        portuguêses 300
        ingleses 2000
        brasileiros 9000
        brasis 400
        anos 30000
        dias 28000
        meses 14000
        semanas 9000
        horas 18000
        minutos 13000
        segundos 10000
        casas 40000
        cafés 9000
        corações 6000
        cidades 22000
        trabalhos 14000
        universidades 12000
        computação 8000
        programação 7000
        teclado 6000
        teclados 3000
        celular 11000
        celulares 5000
        mensagem 26000
        mensagens 15000
        conversa 24000
        conversas 9000
        amigo 45000
        amiga 40000
        amigos 35000
        amigas 20000
        favor 50000
        desculpa 30000
        desculpas 12000
        obrigado 70000
        obrigada 40000
        prazer 36000
        bom 80000
        boa 75000
        bons 30000
        boas 25000
        dia 9500
        tarde 34000
        noite 18000
        madrugada 8000
        hoje 120000
        ontem 90000
        amanhã 15000
        depois 110000
        antes 100000
        sempre 130000
        nunca 120000
        talvez 95000
        claro 100000
        certo 90000
        errado 40000
        verdade 85000
        mentira 30000
        problema 70000
        problemas 40000
        solução 35000
        soluções 12000
        pergunta 60000
        perguntas 25000
        resposta 55000
        respostas 20000
        exemplo 50000
        exemplos 18000
        lingua 14000
        língua 20000
        línguas 7000
        palavra 20000
        letra 15000
        letras 9000
        frase 16000
        frases 11000
        texto 30000
        textos 15000
        arquivo 20000
        arquivos 12000
        sistema 45000
        sistemas 16000
        programa 40000
        programas 22000
        aplicativo 18000
        aplicativos 9000
        internet 60000
        rede 25000
        redes 14000
        conta 50000
        contas 18000
        senha 22000
        senhas 6000
        usuário 24000
        usuários 12000
        contato 20000
        contatos 11000
        endereço 19000
        endereços 7000
        rua 30000
        ruas 12000
        número 40000
        números 16000
        valor 35000
        valores 18000
        preço 28000
        preços 10000
        loja 24000
        lojas 12000
        mercado 26000
        produto 30000
        produtos 20000
        serviço 32000
        serviços 18000
        empresa 38000
        empresas 20000
        governo 42000
        presidente 34000
        país 44000
        países 22000
        mundo 90000
        vida 100000
        morte 60000
        amor 80000
        paz 40000
        guerra 45000
        história 50000
        histórias 15000
        filme 55000
        filmes 30000
        jogo 50000
        jogos 25000
        música 50000
        canção 20000
        canções 9000
        festa 30000
        festas 10000
        férias 25000
        viagem 28000
        viagens 12000
        carro 60000
        carros 28000
        ônibus 20000
        avião 22000
        trem 12000
        estrada 20000
        caminho 26000
        caminhos 9000
        porta 45000
        portas 15000
        janela 22000
        mesa 24000
        cadeira 16000
        cama 30000
        quarto 20000
        cozinha 14000
        banheiro 12000
        parede 15000
        chão 12000
        teto 8000
        jardim 14000
        praia 20000
        campo 18000
        floresta 12000
        rio 16000
        mar 24000
        montanha 10000
        céu 20000
        sol 22000
        chuva 18000
        neve 8000
        vento 14000
        frio 16000
        calor 15000
        verão 12000
        inverno 11000
        primavera 7000
        outono 6000
        animal 20000
        animais 16000
        cachorro 24000
        gato 22000
        cavalo 12000
        pássaro 10000
        peixe 10000
        árvore 12000
        árvores 8000
        flor 12000
        flores 9000
        fruta 9000
        frutas 6000
        pão 14000
        leite 12000
        água 45000
        vinho 10000
        cerveja 11000
        almoço 16000
        jantar 16000
        café 250000
    """.trimIndent().lines().filter { it.isNotBlank() }

    val LINHAS_EN: List<String> = """
        the 900000
        and 880000
        to 860000
        of 840000
        is 820000
        you 800000
        that 780000
        it 760000
        in 740000
        was 720000
        for 700000
        on 680000
        are 660000
        with 640000
        as 620000
        be 600000
        this 580000
        have 560000
        from 540000
        or 520000
        one 500000
        had 480000
        by 460000
        but 440000
        not 420000
        what 400000
        all 380000
        were 360000
        when 340000
        we 320000
        there 300000
        can 280000
        an 260000
        your 240000
        which 220000
        their 200000
        said 190000
        if 180000
        do 170000
        will 160000
        each 150000
        about 140000
        how 130000
        up 120000
        out 110000
        them 100000
        then 95000
        she 90000
        he 85000
        i 80000
        house 70000
        information 60000
        because 55000
        beautiful 50000
        tomorrow 45000
        yesterday 40000
        keyboard 35000
        computer 30000
        telephone 25000
        university 20000
        technology 18000
        programming 16000
        message 15000
        messages 12000
        friend 40000
        friends 30000
        family 45000
        families 18000
        work 80000
        working 30000
        worked 20000
        word 60000
        words 35000
        letter 15000
        letters 10000
        sentence 12000
        sentences 8000
        text 25000
        texts 10000
        system 40000
        systems 15000
        program 30000
        programs 16000
        application 14000
        applications 9000
        internet 35000
        network 20000
        account 25000
        accounts 12000
        password 18000
        user 22000
        users 14000
        same 30000
        only 35000
        first 40000
        world 45000
        door 30000
        other 50000
        time 70000
        night 40000
        money 42000
        book 38000
        books 24000
        music 32000
        water 45000
        food 40000
        school 35000
        cities 15000
        country 30000
        countries 18000
        people 65000
        years 50000
        year 55000
        day 60000
        days 35000
        week 28000
        month 26000
        hour 24000
        minutes 16000
        minute 18000
        second 22000
        today 50000
        night 40000
        morning 34000
        evening 20000
        always 40000
        never 30000
        maybe 28000
        please 45000
        thanks 35000
        sorry 30000
        hello 32000
        goodbye 15000
        problem 32000
        problems 18000
        question 34000
        questions 16000
        answer 30000
        answers 12000
        example 25000
        examples 10000
        language 22000
        languages 12000
        am 75000
    """.trimIndent().lines().filter { it.isNotBlank() }

    val LINHAS_DE_BIGRAMAS_PT: List<String> = """
        de que 500
        de o 300
        de a 200
        que você 400
        que eu 150
        que o 120
        você está 300
        você não 100
        o que 600
        não sei 200
        casa de 120
        eu não 180
    """.trimIndent().lines().filter { it.isNotBlank() }

    val LINHAS_DE_BIGRAMAS_EN: List<String> = """
        the same 300
        the only 200
        the first 180
        do that 400
        do you 100
        i am 250
        how are 220
        are you 210
    """.trimIndent().lines().filter { it.isNotBlank() }

    val ptBr: LexicoDeDicionario by lazy {
        CarregadorDeLexico.construir(Idioma.PT_BR, LINHAS_PT.asSequence(), LINHAS_DE_BIGRAMAS_PT.asSequence())
    }

    val en: LexicoDeDicionario by lazy {
        CarregadorDeLexico.construir(Idioma.EN, LINHAS_EN.asSequence(), LINHAS_DE_BIGRAMAS_EN.asSequence())
    }
}
