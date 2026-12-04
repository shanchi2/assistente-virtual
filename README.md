# Clô 0.8

Clô é a atendente virtual da CoisaPet. O aplicativo roda em Android 8 ou superior. A frase de ativação e a transcrição rodam no aparelho. As respostas faladas usam uma voz local em português do Brasil fornecida pelo Android.

## Instalar e testar

Baixe [Clo.apk](https://github.com/shanchi2/assistente-virtual/raw/refs/heads/downloads/Clo.apk) e abra o arquivo em **Arquivos → Downloads**. Se o Android pedir, permita a instalação pela fonte que abriu o APK. A versão foi assinada com a mesma chave de teste da 0.1 e pode ser instalada por cima.

1. Abra o app, toque em **Ativar escuta** e permita o microfone e as notificações.
2. Diga **“Oi, Clô”**, espere o bip e faça sua pergunta. Também dá para digitar quando a escuta estiver pronta. Pergunte “Quem é você?” para ouvir a apresentação da Clô.
3. Experimente **“Que horas são?”**, **“Qual é a data de hoje?”** ou **“Chove hoje em Cafelândia, São Paulo?”**. Para cidades com o mesmo nome, inclua o estado. A previsão de hoje usa a chance máxima diária de precipitação do Open-Meteo.
4. Use **Desativar escuta** no app ou na notificação para parar.

O clima precisa de internet e funciona sem conta ou chave. Para usar perguntas gerais e pesquisar preços, configure a IA conforme a seção abaixo. A tela mostra a pergunta entendida e a resposta. A busca continua disponível para informações atuais, e as respostas são exibidas e faladas sem referências. Se aparecer “Voz indisponível”, instale a voz em português do Brasil nas configurações de conversão de texto em fala.

## Escuta mais rápida

O bip de ativação é curto e o microfone passa para a pergunta cerca de 115 ms após o início do sinal. O painel acompanha a escuta com um indicador e o espectro de áudio. A Clô estima o ruído ambiente antes da pergunta e encerra a escuta após cerca de 650 ms de silêncio relativo. Quando o reconhecedor fecha um trecho, uma janela adicional permite retomar a fala. O limite total continua sendo de 15 segundos por pergunta.

A função do Supabase pede a resposta principal logo na primeira frase e um resumo curto para explicações longas. Atualize o código da função para aplicar o novo padrão.

## Spotify e Rádio Ao Vivo

- Abra o Spotify ou o Rádio Ao Vivo pelo cartão **Mídia**, inicie a reprodução e volte ao painel. A Clô envia comandos de mídia padrão ao player ativo do Android sem solicitar acesso às notificações.
- Use os botões do painel ou diga **“próxima faixa”**, **“faixa anterior”**, **“pause a música”**, **“retome a música”**, **“aumente o volume”** e **“abaixe o volume”**. O volume atua na mídia do Android. O suporte aos botões de faixa depende do player.
- **“Abre a rádio”** abre o aplicativo Radio Brasil da AppMind, ligado ao [Rádio Ao Vivo](https://www.radio-ao-vivo.com/). Use o botão para abrir o Spotify ou diga **“procura Legião Urbana no Spotify”** com o painel aberto. A seleção inicial da faixa ou estação é feita no respectivo app. O reconhecimento por IA ajuda a transcrever “Spotify”.
- Depois de “Oi, Clô”, o painel mostra barras que reagem ao microfone e o bip toca com mais intensidade, respeitando o volume de mídia. O Android pode baixar temporariamente a reprodução durante a escuta.

## Novidades da 0.5

- O aplicativo corrige “tem jogo da fé hoje?” para “tem jogo da NFL hoje?” quando reconhece esse padrão numa pergunta falada. Perguntas digitadas ficam como escritas.
- A Clô responde de forma mais breve e omite links e referências. Para usar o novo padrão de respostas no Supabase, atualize o código da função e faça deploy novamente.

## Painel de mesa e voz

- O painel mostra relógio, data, clima e a última resposta. Em paisagem, o painel usa duas colunas. Use **Cidade** para informar seu município e estado, por exemplo `Cafelândia, SP`. A previsão é atualizada a cada 30 minutos com o painel aberto.
- **Ajustes → Tela de mesa** controla se a tela fica ligada enquanto o app estiver aberto. **Falar agora** abre o microfone para uma pergunta quando a escuta estiver ativa.
- **Ajustes → Voz e reconhecimento** permite ajustar o tom da voz do Android. Também permite habilitar a transcrição pela IA e a voz neural separadamente.
- Se você já publicou a função `clo` no Supabase, atualize o [index.ts](supabase/functions/aurora/index.ts) da mesma função e faça deploy novamente. O endpoint e o token cadastrados no tablet continuam válidos. A função aceita `CLO_TOKEN` e `CLO_OPENAI_API_KEY`, com os nomes anteriores como alternativa.
- As opções de voz pela IA são opcionais. O reconhecimento envia o trecho depois do bip. A voz neural gera áudio com o texto da resposta. As duas operações podem gerar cobrança na OpenAI. Se falharem, o app retorna ao reconhecimento ou à voz local. O servidor Python atende perguntas em texto e não oferece essas duas operações.

## Configurar a IA e a busca

### Supabase

A [Edge Function da Clô](supabase/functions/aurora/index.ts) é compatível com o aplicativo e não precisa de banco de dados. Pode ser publicada em um projeto existente. Se a função já estiver publicada, atualize o código dela para aplicar a identidade da Clô.

1. No projeto Supabase, abra **Edge Functions** e crie uma função chamada `aurora`. Se usar o editor do painel, substitua o conteúdo padrão pelo arquivo [index.ts](supabase/functions/aurora/index.ts).
2. Em **Secrets**, adicione `OPENAI_API_KEY`, com a chave completa da API, e `AURORA_TOKEN`, com um token aleatório de pelo menos 24 caracteres. Você pode gerar um com `python3 -c 'import secrets; print(secrets.token_urlsafe(32))'`.
3. Desative **Verify JWT with legacy secret** apenas na função `aurora`. A função valida o próprio token antes de chamar a OpenAI. Se usar a CLI, o [config.toml](supabase/config.toml) já define isso. Execute `supabase functions deploy aurora --project-ref SEU_PROJECT_REF`.
4. Copie a URL de invocação da função. O formato é `https://SEU_PROJECT_REF.supabase.co/functions/v1/aurora`. Use essa URL como está no campo **Configurar IA** e preencha o campo **Token** com o valor de `AURORA_TOKEN`.
5. Teste no app com **“Por que o céu é azul?”** e depois com uma pergunta que precise de busca, como **“Qual é o preço do quilo do tomate no varejo em São Paulo nesta semana?”**.

As chamadas à API da OpenAI são cobradas separadamente da hospedagem.

### Servidor Python

A pasta `server/` contém um servidor Python que chama a API Responses da OpenAI com busca na web. Ele recebe apenas a transcrição e até três pares recentes de pergunta e resposta por sessão do app. A chave da OpenAI fica no servidor.

1. Use uma conta da API da OpenAI com faturamento habilitado. Configure `OPENAI_API_KEY` no ambiente do servidor. O uso da API e da busca pode gerar cobrança.
2. Gere um token próprio para a Clô, por exemplo com `python3 -c 'import secrets; print(secrets.token_urlsafe(32))'`, e configure-o no servidor em `AURORA_TOKEN`. Não publique a chave ou o token no GitHub.
3. Hospede o servidor atrás de HTTPS. Use o Dockerfile com contexto `server/` ou execute `python3 server/aurora.py` em Python 3.10 ou superior atrás de um proxy HTTPS. A porta interna padrão é 8080, configurável via `PORT`. A rota `GET /health` verifica o processo. O modelo padrão é `gpt-4.1-mini`, configurável via `OPENAI_MODEL`.
4. No Android, abra **Configurar IA** e preencha o endereço completo `https://seu-servidor/ask` e o token da Clô. Teste com **“Qual é o preço médio do quilo do tomate no varejo em São Paulo nesta semana?”**.

## Compilar

Use Bash, JDK 17 ou 21, curl, zip, unzip e o Android SDK com plataforma 35 e Build Tools 35.0.0. Configure `ANDROID_HOME` ou `ANDROID_SDK_ROOT` e execute `./build.sh`. O script baixa as bibliotecas e o modelo e gera `Aurora.apk`, assinado para testes. Guarde a mesma chave para atualizar versões que você compilar.

O [ZIP com o código](https://github.com/shanchi2/assistente-virtual/raw/refs/heads/downloads/Aurora-codigo.zip) também inclui o servidor.

## Spotify, YouTube e painel 0.8

Para conectar uma conta Spotify de teste, crie um aplicativo com **Web API** no [Spotify for Developers](https://developer.spotify.com/dashboard) e registre `br.com.aurora.spotify://callback` como **Redirect URI**. No cartão **Spotify → Conectar**, informe o **Client ID** e autorize o acesso pelo navegador. Use Spotify Premium para o controle por Spotify Connect. Em modo de desenvolvimento, o proprietário do aplicativo precisa de Premium e a conta que vai testar precisa estar autorizada no aplicativo do Spotify.

O cartão exibe até cinco faixas recentes da conta. Abra o Spotify no dispositivo desejado e comece a reprodução para usá-lo como player ativo. Toque numa faixa recente para reproduzi-la nesse dispositivo ou use os controles. O Spotify pode restringir o volume de alguns dispositivos. Pela voz, use **“próxima faixa no Spotify”** para direcionar o comando à integração.

O atalho **YouTube** abre o aplicativo ou o navegador. Pelo microfone, diga **“procura jazz no YouTube”** para abrir a busca.

Fotos do painel disponíveis no Pexels: [James Wheeler](https://www.pexels.com/photo/lake-and-mountain-417074/) e [Oskar Gross](https://www.pexels.com/photo/sunrise-over-mountain-lake-with-forest-38014054/).
