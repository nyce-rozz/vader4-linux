# Vader 4 Pro para Android

App para configurar o Flydigi Vader 4 Pro pelo celular, por cabo USB e sem root: botões extras, macros, LEDs e backup. Tudo fica gravado na memória do controle e funciona sem o app.

## Usar

1. Instale o APK. É preciso Android 8 ou mais novo, com suporte a acessórios USB (OTG).
2. Coloque o controle no modo XInput e ligue-o ao celular por cabo USB.
3. Abra o app, toque em **Conectar** e aceite o pedido de permissão.
4. Escolha o perfil, faça as mudanças e toque em **Aplicar**.

Enquanto o app está conectado, os jogos não recebem os botões. Para voltar a jogar no mesmo celular, toque em **Mais → Soltar o controle** e reconecte o cabo. **Explorar sem o controle** abre o app com um controle simulado.

## Limites

- Até 5 macros por perfil, dividindo cerca de 130 passos. Apertar e soltar um botão são dois passos. A precisão é de 10 ms.
- A configuração só é gravada pelo cabo, em modo XInput. Veja [Bluetooth](#bluetooth).
- O app só grava no modelo 105 (Vader 4 Pro). As macros só são editadas no formato de configuração 3.1.

## Bluetooth

O controle não aceita configuração por Bluetooth. No firmware 6.9.3.3, os comandos que chegam pelo Bluetooth LE (luz azul) alcançam o mapa de toque na tela, a vibração e a troca de modo, mas não a gravação dos perfis. No modo Xbox (luz branca) não há canal de configuração. O programa oficial também [não configura por Bluetooth](https://github.com/JochemKuipers/flydigi-spacestation-linux/blob/HEAD/docs/bluetooth.md).

O que já está gravado é outra história: pelo código do firmware, macros e botões remapeados funcionam no Bluetooth com luz branca e não funcionam com luz azul. Isso ainda não foi testado em um controle real.

## O que foi testado

O protocolo do perfil A, dos LEDs e do mapeamento de botões é o mesmo do app de Linux, testado em um controle real. O formato das macros vem do [vader-studio](https://github.com/Jone-YIS/vader-studio), testado em um Vader 4 Pro com firmware 6.9.3.3. A gravação nos perfis B, X e Y usa os mesmos comandos do perfil A com outro número de perfil, como o código desse firmware espera. Neste app, macros, perfis B, X e Y e a conexão USB do Android só foram testados com um controle simulado.

Antes de cada gravação o app confere se o perfil ainda é o que ele leu, salva um backup e, depois de gravar, lê de volta para comparar. Para ler o que ficou mesmo salvo, e não a cópia temporária em que o controle trabalha, ele passa por outro perfil antes da leitura.

## Compilar

Com JDK 17 ou mais novo e o Android SDK (plataforma 36):

```bash
cd android
./gradlew :core:test :app:testDebugUnitTest :app:assembleRelease
```

O APK sai em `app/build/outputs/apk/release/`. Sem um `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`), ele é assinado com a chave de depuração. Os testes salvam imagens das telas em `app/build/telas/`.

- `core/`: protocolo, formato da configuração, macros e backups, em Kotlin puro.
- `app/`: conexão USB e telas em Jetpack Compose.

## Formato das macros

Os bytes 230 a 767 da configuração guardam as macros: quantidade (1 byte), posição de cada uma em unidades de 4 bytes (5 bytes) e os registros. Cada registro é `[botão, passos (16 bits), modo]`, seguido dos passos `[tempo ÷ 10 ms (16 bits), botão, evento]`. O modo é 1 (uma vez), 2 (enquanto segura) ou 3 (liga e desliga). O evento é 1 para apertar e 0 para soltar. O intervalo de repetição, dividido por 10 ms, fica nos bytes 820 a 824. No mapa de botões, o destino 32 significa "macro".

## Licença

GPL-3.0 ou posterior, como o resto do repositório. Fonte Saira sob a SIL OFL (`app/OFL-Saira.txt`).
