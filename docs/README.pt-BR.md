# Legacy Game Tools

[![GitHub stars](https://img.shields.io/github/stars/Android-Mods-Tools/legacy-game-tools?style=flat-square&color=e0a500)](https://github.com/Android-Mods-Tools/legacy-game-tools/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/Android-Mods-Tools/legacy-game-tools/total?style=flat-square&color=007ec6)](https://github.com/Android-Mods-Tools/legacy-game-tools/releases)
[![GitHub release](https://img.shields.io/github/v/release/Android-Mods-Tools/legacy-game-tools?style=flat-square&color=2da44e)](https://github.com/Android-Mods-Tools/legacy-game-tools/releases/latest)
![Android 16+](https://img.shields.io/badge/Android-16%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · Português (Brasil) · [Bahasa Indonesia](README.id.md) · [Türkçe](README.tr.md) · [Español](README.es.md)

**Requisitos:** dispositivo ARM64 com Android 16 (API 36) ou superior, root e um framework compatível com `Xposed API 102`, como o Vector.

O Legacy Game Tools é um módulo de compatibilidade que corrige travamentos na inicialização das demos de D4DJ D4U e SEKAI em versões modernas do Android. É possível ativar a correção separadamente por jogo, e o SEKAI também conta com opções de vida e tempos de espera.

## Jogos suportados

| Jogo | Versão suportada | Nome do pacote |
| --- | --- | --- |
| Demo de D4DJ D4U | 1.2.1 / code 8 | `com.bushiroad.d4djddedition` |
| Demo de SEKAI | 1.0.0 / code 200005 | `com.sega.pjsekai.re` |

A correção de inicialização aplica-se apenas às compilações específicas `arm64-v8a` do motor Unity presentes nessas demos, não a outros apps com o mesmo nome, versões completas ou compilações diferentes do motor.

Você pode salvar as configurações no Legacy Game Tools antes mesmo de instalar o jogo; com o jogo selecionado no framework, elas entram em vigor já na primeira abertura após a instalação.

## Recursos principais

### Correção de compatibilidade de inicialização (ambos os jogos)

Versões antigas do Unity podem esgotar sua tabela de rastreamento de memória e fechar quando o Android distribui alocações por uma faixa ampla de endereços. O módulo rastreia apenas os endereços que não cabem na tabela original, enquanto o próprio jogo continua alocando e liberando memória.

### Opções para a demo de SEKAI

Estes recursos exigem **1.0.0 / code 200005** com **Ativar correção de compatibilidade** ligada e passam a valer na próxima inicialização do processo do jogo:

- **[IDs de BPM alfanuméricos de dois caracteres](sekai-bpm.md)** são suportados automaticamente junto com a correção, permitindo ler IDs como `0A` e `ZZ` sem alterar valores de BPM, tempo das notas ou áudio.
- **Evitar perda de vida durante lives** (ativado por padrão) impede apenas a dedução de vida, preservando erros (miss), pontuação, combos e recuperação. Concluir uma música e chegar à tela de resultados ainda não foi verificado em dispositivo físico. [Detalhes da proteção de vida](sekai-life.md)

**[Redução de esperas na tela de título e início de live](sekai-flow.md)** possui duas chaves independentes (ambas ativadas por padrão), preservando carregamento de dados, autenticação e sincronização de música e notas:

- **Tocar para pular chamada de título** permite avançar tocando enquanto a fala aguarda ou reproduz, sem esperar o término do áudio.
- **Encurtar transições brancas no início da live** remove o atraso antes do fade branco mantendo sua duração e efeitos de partículas; no modo solo, após o áudio ficar pronto, confirma o fim do fade e da transição própria do jogo para encerrar a espera fixa de 6 segundos no quadro seguinte (ou aguarda os ~6 segundos habituais se não puder confirmar).

### Controles, aparência e licenças

- Cada cartão de jogo permite configurar previamente, verificar se a correção esteve ativa na última abertura e abrir jogos instalados via **Abrir jogo**.
- Ative **Material You (Dynamic Color)** na interface Material 3 para acompanhar as cores do papel de parede (ou usar o tema azul padrão quando desativado/não suportado).
- A tela completa **Licenças de código aberto** lista licenças e avisos do aplicativo e componentes, com busca por nome, licença ou ID e cópia de texto.

## Idiomas suportados

O aplicativo suporta todos os 10 idiomas e se integra às configurações de idioma por aplicativo do Android 13+ (`android:localeConfig`):

- 日本語 (`ja`)
- English (`en`)
- 한국어 (`ko`)
- 简体中文 (`zh-CN`)
- 繁體中文 (`zh-TW`)
- Русский (`ru`)
- Português (Brasil) (`pt-BR`)
- Bahasa Indonesia (`id`)
- Türkçe (`tr`)
- Español (`es`)

## Segurança e desempenho

### Proteção contra falhas (CrashGuard)

Falhas enquanto a correção está desativada são ignoradas. Se um jogo falhar ao iniciar três vezes seguidas com a correção ligada, o CrashGuard pausa automaticamente os hooks de compatibilidade daquele jogo a partir da próxima abertura. Ele consulta `ApplicationExitInfo` para não contar encerramentos normais como falhas e ignora tentativas anteriores se passaram mais de 10 minutos desde a última abertura.

Se aparecer **Pausado pela proteção contra falhas**, selecione **Redefinir proteção contra falhas** para o jogo e confirme; os hooks voltam a funcionar na próxima abertura. A proteção também é redefinida automaticamente quando o módulo, o jogo ou a compilação do sistema muda.

### Descoberta dinâmica de hooks e cache

A busca em segundo plano pelo manipulador de foco do Unity ocorre apenas quando **Tocar para pular chamada de título** está ativa no SEKAI, com cache por APK do jogo, versão do módulo e compilação do sistema.

### Primeiro desbloqueio após o boot

Hooks que dependem de configurações ou cache aguardam o [primeiro desbloqueio após o boot](first-unlock.md) por meio do evento nativo do Android, sem polling nem serviço residente; bloqueios posteriores não repetem a inicialização.

### Otimização de tamanho e hot reload

Compilações de lançamento usam R8 para reduzir uso de memória DEX no processo do jogo, empacotam bibliotecas nativas apenas para `arm64-v8a` e mantêm somente os 10 idiomas suportados (`en`, `ja`, `ko`, `zh-rCN`, `zh-rTW`, `ru`, `pt-rBR`, `in`, `tr`, `es`).

Depois que o jogo carrega a biblioteca nativa de compatibilidade, o módulo recusa hot reloads; feche o jogo completamente e reabra-o para aplicar atualizações.

## Instalação e uso

1. Instale o APK de lançamento assinado em [GitHub Releases](https://github.com/Android-Mods-Tools/legacy-game-tools/releases) ou pelo [Android Mods Manager](https://github.com/Android-Mods-Tools/AndroidModsManager).
2. Ative o Legacy Game Tools no Vector ou outro framework com suporte a `Xposed API 102`, selecionando apenas as duas demos listadas acima (SystemUI e framework do sistema não são necessários).
3. No Legacy Game Tools, verifique se **Ativar correção de compatibilidade** está ligada para o jogo desejado e ajuste as opções do SEKAI conforme necessário.
4. Se o jogo estiver aberto, feche-o completamente e abra novamente. Não é necessário alterar o APK, dados salvos nem reiniciar o dispositivo.

**Para desativar**, desligue **Ativar correção de compatibilidade** do jogo ou desative o módulo no framework e reinicie o jogo; não é preciso apagar dados do jogo.

## Verificação e limitações

Os serviços online de ambas as demos foram encerrados. O módulo não restaura conectividade de servidor nem distribui dados de jogo; o avanço além das telas de rede e o funcionamento completo não são garantidos.

Comportamento verificado em um **Galaxy S26 Ultra com Android 17**:

| Jogo | Comportamento verificado |
| --- | --- |
| D4DJ D4U | O jogo chegou à tela de espera de rede (Connecting…). |
| SEKAI | Exibiu o aviso inicial; tocar durante a chamada de título abriu o menu de live e uma sessão começou após a transição branca. [Notas de teste em dispositivo](sekai-flow-validation.md) |

Outras versões de sistema e dispositivos não foram verificados. O Legacy Game Tools é um módulo não oficial sem afiliação com os detentores dos direitos dos jogos.

## Licença e documentação relacionada

O Legacy Game Tools é distribuído sob a [MIT License](../LICENSE) e não inclui binários, imagens, áudio ou bibliotecas Unity dos jogos.

### Documentação para desenvolvedores

- [Análise da falha de inicialização e implementação](development.md)
- [Ambiente de build](build-environment.md)
- [Assinatura e processo de lançamento](releasing.md)
- [Otimizações de CPU/memória e cobertura de testes](efficiency.md)

## Apoie o desenvolvimento

Se este projeto é útil para você, considere apoiar meu trabalho pelo [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Apoie o desenvolvimento](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
