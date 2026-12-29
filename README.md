# vader4-linux

Configurador para Linux do controle **Flydigi Vader 4 Pro**: LEDs e botões extras (C, Z, M1–M4), com interface gráfica (GTK4) e linha de comando.

As configurações são gravadas **na memória do próprio controle**, como faz o app oficial da Flydigi. O app no PC só é necessário para mudar a configuração.

> Projeto não oficial, sem ligação com a Flydigi. Use por sua conta e risco. O app faz backup automático da configuração do controle antes da primeira gravação.

**No Android:** há também um app para celular, com macros por Bluetooth ou cabo, em [`android/`](android/README.md).

## O que funciona

| Recurso | Estado |
|---|---|
| LED cor fixa (qualquer cor, brilho 0–100) | ✅ testado |
| LED arco-íris em fluxo (com velocidade) | ✅ testado (formato de fábrica) |
| LED desligado | ✅ |
| Mapear C, Z, M1–M4 para A/B/X/Y/LB/RB/LT/RT/L3/R3/D-pad/Start/Select | ✅ testado |
| Backup e restauração | ✅ |
| LED respiração / gradiente / reativo | ❌ ainda não decifrado |
| Macros | ❌ só no [app de Android](android/README.md) |
| Turbo, curvas de analógico e gatilho | ❌ ainda não |
| Modo DInput, Switch ou Bluetooth | ❌ só modo **XInput com cabo USB** (no Android, também [Bluetooth](android/README.md)) |

Testado com firmware 6.9.5.9 (modelo 105) no Arch Linux.

## Instalação

```bash
git clone https://github.com/nyce-rozz/vader4-linux.git
cd vader4-linux
./install.sh
```

O instalador:
- verifica Python 3, libusb-1.0, GTK 4 e PyGObject. Se faltar algo, oferece instalar pelo gerenciador de pacotes da sua distro (pacman, apt, dnf ou zypper);
- instala o app em `~/.local/share/vader4/app` e cria os comandos `vader4` e `vader4-gui` em `~/.local/bin`;
- adiciona **Vader 4 Pro** ao menu de aplicativos;
- instala uma regra udev (pede `sudo`) que dá ao seu usuário acesso ao USB do controle sem root. A regra só vale para controles com fabricante USB "Flydigi".

Depois de instalar, **desconecte e reconecte o controle**.

Para remover: `./uninstall.sh`. Os backups ficam em `~/.local/share/vader4`.

## Uso

Coloque o controle no **modo XInput** e conecte por **cabo USB**. No `lsusb` ele aparece como `045e:028e Microsoft Corp. Xbox360 Controller`.

**Interface gráfica:** abra "Vader 4 Pro" no menu ou rode `vader4-gui`.

**Linha de comando:**

```bash
vader4 info                              # modelo e firmware
vader4 led show                          # configuração atual dos LEDs
vader4 led steady ff0000 --brilho 80     # vermelho fixo
vader4 led off
vader4 buttons show                      # mapeamento de C, Z, M1–M4
vader4 buttons map M1 A                  # M1 passa a ser A
vader4 buttons map M1 none               # volta ao padrão
vader4 led restore ~/.local/share/vader4/original-led.bin
vader4 buttons restore ~/.local/share/vader4/original-config.bin
```

> No modo XInput, M1–M4 no padrão não aparecem para os jogos. Mapeie cada um para um botão comum.

Enquanto o app fala com o controle, o driver `xpad` é desligado dessa interface por alguns segundos. Depois ele é religado automaticamente.

## Como funciona (protocolo)

O controle recebe pacotes de 15 bytes no endpoint USB `0x05` e responde no `0x81`. O formato é `A5 <comando> <parâmetros…> <checksum>`, em que o checksum é a soma dos 14 primeiros bytes.

| Comando | Função |
|---|---|
| `16` | informações do aparelho |
| `33` / resposta `34` | ler configuração (840 bytes, 84 blocos de 10) |
| `37` + `36` | gravar configuração |
| `38` / resposta `39` | ler LEDs (500 bytes, 50 blocos de 10) |
| `42` + `41` | gravar LEDs |

**LEDs:** 20 bytes de cabeçalho (o modo fica no byte 8, o brilho no 6 e a velocidade no 5), seguidos de 16 quadros de 10 cores RGB em escala 0–100. O Vader 4 Pro usa 6 LEDs por quadro.

**Botões:** a partir do byte 13 há 32 entradas de 3 bytes: `[botão destino, tipo turbo, turbo]`. O valor `ff` significa "sem mapeamento".

O protocolo é o mesmo da família Vader 3 Pro documentada pelo [flydigictl](https://github.com/pipe01/flydigictl), com diferenças no tamanho dos blocos e na versão da configuração.

## Créditos e licença

O protocolo foi baseado no trabalho do [pipe01/flydigictl](https://github.com/pipe01/flydigictl) (GPL-3.0). Por isso este projeto também é distribuído sob a **GNU GPL v3.0 ou posterior**: <https://www.gnu.org/licenses/gpl-3.0.html>.
