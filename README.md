# InkLens

Tradutor instantâneo de tela para **Android 11+**, criado especialmente para ler **manhwas, mangás, manhuas e páginas web** em outros idiomas traduzindo diretamente para o **português (pt-BR)** — sem sair do app atual e substituindo o texto no lugar como se fosse originalmente em português.

## Principais recursos

- **100% no aparelho (offline e quase instantâneo):** usa **Google ML Kit** (OCR + Tradução local) com latência típica de ~250–400 ms após o download único dos pacotes de idioma.
- **Substituição natural sem estragar a arte:**
  - Amostra automaticamente a cor real do fundo do balão/página e da tinta original.
  - Apaga cirurgicamente linha a linha para preservar as bordas desenhadas dos balões de manhwa.
  - Agrupa linhas e blocos do mesmo balão antes de traduzir e normaliza diálogos em `CAIXA ALTA` para traduções mais naturais.
  - Ajusta dinamicamente o tamanho da fonte (incluindo tipografia estilo quadrinhos no modo Manhwa) e suporta texto vertical de mangás japoneses/chineses.
- **5 idiomas de origem → Português:** Inglês (e modo Auto EN/ES), Coreano (Hangul), Japonês, Chinês e Espanhol.
- **Leitura fluida de webtoons e sites:**
  - **Overlay transparente a toques:** role o manhwa normalmente mesmo com a tradução visível; o overlay limpa no instante em que a tela se move.
  - **Bolha flutuante discreta:** 1 toque traduz/limpa a tela inteira; segurar a bolha abre o menu rápido.
  - **Modo Auto-Scroll (opcional):** traduz automaticamente poucos milissegundos após você parar de rolar.
  - **Modo Circule / Selecionar Área:** estilo *Circule para Pesquisar* para traduzir apenas um balão ou trecho específico.
  - **Modo Copiar / Ver Original:** toque em qualquer balão traduzido para comparar com o original e copiar.
  - **Quick Settings Tile:** ligue/desligue a bolha direto da barra de notificações.

## Como instalar no celular (APK)

1. Baixe o arquivo `InkLens-v1.0.0.apk` na aba **Releases** deste repositório diretamente no celular.
2. Abra o arquivo baixado e permita a instalação de apps desconhecidos se solicitado.
3. Abra o **InkLens**, baixe os pacotes de idioma offline desejados (ex: Inglês e Coreano).
4. Toque em **Abrir Acessibilidade e Ativar InkLens** → **Apps instalados** → ative **InkLens — Tradução Instantânea**.
   - **Nota para Android 13, 14, 15 e 16:** caso apareça *"Configuração restrita"* ao tentar ativar a acessibilidade, toque em **Abrir Informações do App** dentro do InkLens → menu `⋮` (canto superior direito) → **Permitir configurações restritas**, e volte para Acessibilidade.
5. Volte ao InkLens e toque em **Ativar Bolha Flutuante** (ou use o atalho **InkLens** nas Configurações Rápidas).

## Gestos da bolha flutuante

| Ação | Comportamento |
| :--- | :--- |
| **1 toque** | Traduz a tela inteira (ou oculta a tradução atual) |
| **Segurar (toque longo)** | Abre o menu rápido (Circule/Área, Auto-Scroll, Idioma, Estilo, Copiar, Ocultar) |
| **Arrastar** | Move para qualquer altura e encaixa suavemente na borda esquerda ou direita |
| **Rolar o manhwa / site** | Limpa a tradução antiga automaticamente (e retraduz sozinho se Auto-Scroll estiver ativo) |

## Compilar a partir do código-fonte

Requisitos: JDK 17 e Android SDK (API 36).

```bash
./gradlew assembleRelease
```

O APK será gerado em `app/build/outputs/apk/release/`.
