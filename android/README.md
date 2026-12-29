# Vader 4 Pro para Android

App para usar macros e botões extras do Flydigi Vader 4 Pro no celular, sem root. Há dois jeitos de conectar:

| | Bluetooth | Cabo USB |
| --- | --- | --- |
| Quem toca as macros | O celular, também com o app fechado | O próprio controle, em qualquer aparelho |
| Botões extras e perfis | ✅ guardados no celular | ✅ gravados no controle |
| LEDs e backup | ❌ | ✅ |
| Precisa de | [Shizuku](https://shizuku.rikka.app/) (gratuito) | Celular com USB OTG |

É preciso Android 8 ou mais novo. **Explorar sem o controle** abre o app com um controle simulado.

## Usar por Bluetooth

1. Coloque a chave de trás do controle em Bluetooth, segure ◯ + A até a luz ficar **azul** e pareie com o celular.
2. Instale o Shizuku e inicie-o pela depuração sem fio. Ele mostra os passos. No Android 10 ou mais antigo, isso precisa de um computador.
3. No app, toque em **Conectar por Bluetooth**, autorize e toque em **Ligar macros**.

Cada mudança vale na hora. As macros continuam com o app fechado e param em **Mais → Desligar macros** ou quando o celular reinicia. Depois de reiniciar, inicie o Shizuku e abra o app.

## Usar pelo cabo

1. Coloque o controle no modo XInput e ligue-o ao celular por cabo USB.
2. Toque em **Conectar pelo cabo** e aceite o pedido de permissão.
3. Escolha o perfil, faça as mudanças e toque em **Aplicar**.

Enquanto o app está conectado pelo cabo, os jogos não recebem os botões. Para voltar a jogar no mesmo celular, toque em **Mais → Soltar o controle** e reconecte o cabo.

## Limites

- Até 5 macros por perfil, dividindo cerca de 130 passos. Apertar e soltar um botão são dois passos. A precisão é de 10 ms.
- Por Bluetooth, o controle original continua na lista do Android, mudo, ao lado do virtual (`Microsoft X-Box 360 pad`). Um jogo que separa jogadores por controle pode tratar o virtual como o segundo.
- Por Bluetooth não há vibração.
- Pelo cabo, o app só grava no modelo 105 (Vader 4 Pro). As macros só são editadas no formato de configuração 3.1.

## Como funciona o Bluetooth

O controle não aceita configuração por Bluetooth. No firmware 6.9.3.3, os comandos que chegam por ele não alcançam a gravação dos perfis, e com a luz azul o controle nem executa as macros que já tem. Mas com a luz azul todos os botões extras chegam ao celular.

Então o celular faz o trabalho. Um serviço aberto pelo Shizuku, com as permissões de depuração, lê o controle em `/dev/input` e o segura só para si, aplica o perfil e escreve o resultado em um controle virtual criado por `/dev/uinput`. Com a luz branca isso não serve, porque os botões extras não aparecem.

## O que foi testado

O protocolo do perfil A, dos LEDs e do mapeamento de botões é o mesmo do app de Linux, testado em um controle real. O formato das macros vem do [vader-studio](https://github.com/Jone-YIS/vader-studio), testado em um Vader 4 Pro com firmware 6.9.3.3. A gravação nos perfis B, X e Y usa os mesmos comandos do perfil A com outro número de perfil, como o código desse firmware espera. Neste app, macros, perfis B, X e Y e a conexão USB do Android só foram testados com um controle simulado.

O modo Bluetooth foi testado de ponta a ponta em um Android 14 emulado, com o Shizuku 13.5.4 e um controle simulado pelo kernel com o descritor HID de um Vader 4 Pro real. Ainda falta testar com um controle e um celular de verdade.

Antes de cada gravação o app confere se o perfil ainda é o que ele leu, salva um backup e, depois de gravar, lê de volta para comparar. Para ler o que ficou mesmo salvo, e não a cópia temporária em que o controle trabalha, ele passa por outro perfil antes da leitura.

## Compilar

Com JDK 17 ou mais novo, o Android SDK (plataforma 36) e o NDK 28.2.13676358:

```bash
cd android
./gradlew :core:test :app:testDebugUnitTest :app:assembleRelease
```

O APK sai em `app/build/outputs/apk/release/`. Sem um `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`), ele é assinado com a chave de depuração. Os testes salvam imagens das telas em `app/build/telas/`.

- `core/`: protocolo, formato da configuração, macros, backups e o motor do modo Bluetooth, em Kotlin puro.
- `app/`: conexão USB, serviço do Shizuku, acesso nativo ao controle (`src/main/jni/pad.c`) e telas em Jetpack Compose.

## Formato das macros

Os bytes 230 a 767 da configuração guardam as macros: quantidade (1 byte), posição de cada uma em unidades de 4 bytes (5 bytes) e os registros. Cada registro é `[botão, passos (16 bits), modo]`, seguido dos passos `[tempo ÷ 10 ms (16 bits), botão, evento]`. O modo é 1 (uma vez), 2 (enquanto segura) ou 3 (liga e desliga). O evento é 1 para apertar e 0 para soltar. O intervalo de repetição, dividido por 10 ms, fica nos bytes 820 a 824. No mapa de botões, o destino 32 significa "macro".

## Licença

GPL-3.0 ou posterior, como o resto do repositório. Fonte Saira sob a SIL OFL (`app/OFL-Saira.txt`).
