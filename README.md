# Clô 0.9.2

Clô é a atendente virtual da CoisaPet. O aplicativo roda em Android 8 ou superior. A frase de ativação e a transcrição rodam no aparelho. As respostas faladas usam uma voz local em português do Brasil fornecida pelo Android.

## Instalar e testar

Baixe [Clo.apk](https://github.com/shanchi2/assistente-virtual/raw/refs/heads/downloads/Clo.apk) e abra o arquivo em **Arquivos → Downloads**. Se o Android pedir, permita a instalação pela fonte que abriu o APK. A versão foi assinada com a mesma chave de teste da 0.1 e pode ser instalada por cima.

1. Abra o app, toque no **ícone do microfone** e permita o microfone e as notificações.
2. Diga **“Oi, Clô”**, espere o bip e faça sua pergunta. Pergunte “Quem é você?” para ouvir a apresentação da Clô.
3. Experimente **“Que horas são?”**, **“Qual é a data de hoje?”** ou **“Chove hoje em Cafelândia, São Paulo?”**. Para cidades com o mesmo nome, inclua o estado. A previsão de hoje usa a chance máxima diária de precipitação do Open-Meteo.
4. Toque de novo no microfone ou use **Desativar** na notificação para parar.

O clima precisa de internet e funciona sem conta ou chave. Para usar perguntas gerais e pesquisar preços, configure a IA conforme a seção abaixo. A tela mostra a pergunta entendida e a resposta no cartão abaixo do rádio. A home ocupa a tela inteira, e textos longos rolam apenas dentro desse cartão. A busca continua disponível para informações atuais, e as respostas são exibidas e faladas sem referências. Se aparecer “Voz indisponível”, instale a voz em português do Brasil nas configurações de conversão de texto em fala.

## Escuta mais rápida

O bip de ativação é curto e o microfone passa para a pergunta cerca de 115 ms após o início do sinal. O painel acompanha a escuta com um indicador e o espectro de áudio. A Clô estima o ruído ambiente antes da pergunta e encerra a escuta após cerca de 650 ms de silêncio relativo. Quando o reconhecedor fecha um trecho, uma janela adicional permite retomar a fala. O limite total continua sendo de 15 segundos por pergunta.

A função do Supabase pede a resposta principal logo na primeira frase e um resumo curto para explicações longas. Atualize o código da função para aplicar o novo padrão.

## Rádio e agenda no painel

- Em **Rádio → Estações**, toque em **Teste de som (Clô)** ou diga **“toca o teste de som”** para ouvir um trecho original incluído no app. Se ainda não houver estações salvas, **“toca a rádio”** toca o mesmo teste. Para rádio ao vivo, adicione o nome da estação e o endereço HTTPS direto de uma transmissão autorizada.
- Diga **“toca a rádio [nome]”**, **“próxima estação”**, **“pause a rádio”**, **“retome a rádio”**, **“aumente o volume”** ou **“abaixe o volume”**. O painel também tem esses controles. A Clô abaixa o rádio enquanto escuta ou responde.
- Em **Agenda → Conectar agenda**, autorize a leitura dos calendários que o Android já sincroniza. O painel mostra os próximos compromissos. Você pode dizer **“leia minha agenda”**, **“agenda de hoje”** ou **“qual é meu próximo compromisso?”**. Os dados de eventos são lidos e falados no próprio dispositivo.
- Em telas largas na horizontal, o relógio, o clima e a agenda ocupam cerca de 70% da largura. A escuta e o rádio ficam nos 30% restantes.

## Novidades da 0.5

- O aplicativo corrige “tem jogo da fé hoje?” para “tem jogo da NFL hoje?” quando reconhece esse padrão numa pergunta falada.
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

Fotos do painel disponíveis no Pexels: [James Wheeler](https://www.pexels.com/photo/lake-and-mountain-417074/) e [Oskar Gross](https://www.pexels.com/photo/sunrise-over-mountain-lake-with-forest-38014054/).
