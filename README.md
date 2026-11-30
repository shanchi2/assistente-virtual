# Aurora 0.1

Protótipo de assistente de mesa para Android 8.0 ou superior. O reconhecimento de voz usa um modelo em português incluído no aplicativo. As respostas faladas usam uma voz local em português do Brasil fornecida pelo Android.

## Primeiro teste

1. Instale o APK no tablet e abra o aplicativo.
2. Toque em **Ativar escuta** e autorize o microfone e as notificações.
3. Espere aparecer **Ouvindo “Oi, Aurora”…**. A primeira abertura prepara o modelo.
4. Diga **“Oi, Aurora”**, espere o bip e pergunte **“Que horas são?”** ou **“Qual é a data de hoje?”**.
5. Ligue a caixa de som e repita. Depois, apague a tela, espere alguns minutos e repita novamente.
6. Use **Desativar escuta** no app ou na notificação para parar.

Se aparecer “Voz indisponível”, instale os dados de voz em português do Brasil nas configurações de conversão de texto em fala do aparelho. Se o tablet tiver USB-C sem P2, use um adaptador USB-C para P2 com DAC compatível.

A escuta precisa ser iniciada com o app aberto. Ela usa um serviço Android em primeiro plano. O fabricante e as configurações de bateria do aparelho podem interferir no teste com a tela apagada.

## Compilar

Use Bash, JDK 17 ou 21, curl, zip, unzip e o Android SDK com a plataforma 35 e Build Tools 35.0.0. Configure `ANDROID_HOME` ou `ANDROID_SDK_ROOT` e execute `./build.sh`. O script baixa as bibliotecas e o modelo e gera `Aurora.apk`, assinado para testes. Guarde a mesma chave para futuras instalações por cima da versão que você próprio compilar.

## Baixar o APK

Baixe [Aurora.apk](https://github.com/shanchi2/assistente-virtual/raw/refs/heads/downloads/Aurora.apk) ou [Aurora-codigo.zip](https://github.com/shanchi2/assistente-virtual/raw/refs/heads/downloads/Aurora-codigo.zip). Para instalar, abra `Aurora.apk` em **Arquivos → Downloads** no Android. Se o sistema pedir, autorize temporariamente a instalação pela fonte que abriu o arquivo.
