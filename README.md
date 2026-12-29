# GymTracker

> Aplicação mobile desenvolvida no âmbito da unidade curricular de **Tópicos Avançados de Computação Móvel (TAC)** do 3.º ano da Licenciatura em Engenharia Informática.

**GymTracker** é uma solução para acompanhamento de treinos no ginásio. Combina uma **aplicação Android nativa** desenvolvida em Kotlin com Jetpack Compose com um **sistema de registo por voz** e integração com hardware IoT (placa ESP32 estilo "Tamagotchi" com firmware XiaoZhi 2.6.0), além de sincronização em nuvem via **Firebase**, servidor de ponte online (**Render com HTTPS/WSS**) e suporte para **modo offline de demonstração**.

---

## Principais Funcionalidades

- **Gestão de Treinos & Séries:** Criação, edição e histórico de treinos (séries, repetições, carga em kg e perceção de esforço/sensação: *Fácil*, *Bom*, *Difícil* e *Dor*).
- **Recomendador de Cargas (`WeightAdvisor`):** Regras fixas que analisam o histórico de desempenho e a sensação das séries anteriores para sugerir ajustes de carga nos treinos seguintes.
- **Consulta de Cargas por Voz:** Possibilidade de perguntar diretamente à placa ESP32 *"Que peso uso no leg press?"* (ou qualquer outro exercício), obtendo no ecrã da placa a recomendação calculada pela aplicação.
- **Catálogo de Exercícios:** Base de dados com categorização por grupo muscular, equipamento e marcação de exercícios favoritos.
- **Registo por Voz:** Transcrição via IA (Groq Whisper) e interpretação por regras fixas em português após uma pausa de 2 segundos de silêncio (ex: *"Leg press, 3 séries de 10 com 80 quilos, foi fácil"*).
- **Integração IoT (Ponte ESP32 / Tamagotchi):** Comunicação com dispositivo ESP32 para receber voz e enviar feedback visual para o ecrã do hardware (`olhos/` com 9 expressões desenhadas de raiz: *neutral*, *happy*, *sad*, *angry*, *loving*, *sleepy*, *surprised*, *thinking* e *winking*, além de legendas).
- **Ponte de Voz Online (Render & HTTPS/WSS):** Possibilidade de alojar o servidor de ponte na nuvem (Render) com encriptação segura HTTPS e WebSockets (`wss://`), eliminando a necessidade de manter o PC ligado na mesma rede Wi-Fi local.
- **Resumo de Treino em Texto:** Apresentação em formato de texto do volume total, volume por exercício, melhor série e comparação direta com o treino anterior (sem gráficos ou recordes automáticos).
- **Firebase Cloud Sync & Auth:** Autenticação (Email/Password e Google Sign-In) e sincronização em tempo real com Cloud Firestore.
- **Modo Demonstração:** Permite abrir e utilizar a aplicação sem internet ou conta Firebase. Compilou e passou nos testes, mas nunca foi aberta num aparelho. (A primeira compilação do projeto requer ligação à internet para descarregar as dependências).

---

## Arquitetura e Estrutura do Repositório

O projeto adota o padrão **MVVM com repositórios** no Android e um servidor de voz assíncrono em Python baseado em **aiohttp**, preparado para execução local ou em plataformas cloud (Render com HTTPS e WSS).

```
GymTracker-TAC/
├── app/                                  # Módulo Android Principal
│   ├── build.gradle.kts                  # Configurações de Build (Modo Demo vs Firebase)
│   ├── schemas/                          # Migrações e Schemas da Base de Dados Room
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── java/com/example/gymtrackermobile/
│       │   │   ├── data/                 # Camada de Dados (Room DB, Firestore, Repositórios, Bridge API)
│       │   │   ├── demo/                 # Dados de Demonstração (DemoData para modo offline)
│       │   │   ├── model/                # Entidades Room e Modelos de Domínio (Workout, Exercise, Set, etc.)
│       │   │   ├── progress/             # Recomendador de peso (WeightAdvisor) & Resumos em texto
│       │   │   ├── ui/                   # Interface Jetpack Compose (Material Design 3, Temas, Navigation)
│       │   │   ├── viewmodel/            # ViewModels (StateFlow / Padrão MVVM)
│       │   │   └── voice/                # Interpretação por regras fixas de voz em português
│       │   └── res/                      # Recursos Android (Strings, Layouts, Ícones)
│       ├── androidTest/                  # Testes de Instrumentação (Apenas em Emulador)
│       └── test/                         # Testes Unitários Kotlin
├── olhos/                                # Animações e script de geração de imagens de raiz para o ecrã do ESP32
│   ├── olhos.py                          # Desenha de raiz as 9 animações visuais e gera o binário de assets
│   ├── README.md                         # Instruções de reconstrução do binário XiaoZhi
│   └── *.gif                             # GIFs de referência das 9 expressões (neutral, happy, sad, angry, etc.)
├── ponte/                                # Servidor Ponte de Voz (Python Backend & ESP32 Bridge via aiohttp)
│   ├── ponte.py                          # Servidor principal (aiohttp / WebSockets / REST API / Render HTTPS)
│   ├── fala.py                           # Descodificação de áudio (Opus) e transcrição via Groq Whisper
│   ├── armazem.py                        # Persistência SQLite local de transcrições
│   ├── simular.py                        # Simulador CLI de placa ESP32 (para testes sem hardware)
│   ├── comparar.py                       # Ferramenta de avaliação de precisão de vocabulário
│   ├── test_ponte.py                     # Suíte de testes automatizados com Pytest (incluindo testes HTTPS)
│   └── requirements.txt                  # Dependências Python
├── relatorio/                            # Relatórios e documentação técnica de suporte
├── docs/                                 # Documentação adicional do projeto
├── firestore.rules                       # Regras de segurança do Cloud Firestore
├── build.gradle.kts                      # Gradle Root
├── settings.gradle.kts                   # Definições do Projeto Gradle
└── README.md                             # Documentação do Projeto
```

---

## Tecnologias Utilizadas

### Android App
- **Linguagem:** Kotlin 2.x
- **UI Toolkit:** Jetpack Compose com Material Design 3
- **Arquitetura:** MVVM com repositórios + StateFlow / Coroutines
- **Base de Dados Local:** Room Database (com suporte a migrações)
- **Rede / API:** Retrofit 2 + Gson Converter (suporta ligações HTTP locais e HTTPS remotas para a Ponte de Voz)
- **Autenticação & Cloud:** Firebase Auth (Email/Password e Google Sign-In), Cloud Firestore
- **Testes:** JUnit 4, Espresso, Compose UI Testing, Room Testing

### Ponte de Voz & Hardware (Python Subsystem)
- **Linguagem:** Python 3.11+
- **Servidor Web & WebSockets:** aiohttp (com suporte a proxy inverso / terminação TLS via cabeçalho `X-Forwarded-Proto` no Render)
- **Alojamento Cloud:** Render (servidor online autónomo sem dependência de PC local)
- **Transcrição de Voz (IA):** Groq API usando o modelo `whisper-large-v3` (com fallback automático para `whisper-large-v3-turbo` se o limite do plano gratuito for atingido)
- **Animações da Placa (`olhos/`):** Script Python (`olhos.py` com Pillow 13.0.0) que desenha de raiz as 9 expressões no ecrã para gerar o pacote binário de assets, a partir do repositório indicado pelo docente.
- **Base de Dados Local:** SQLite

---

## Como Instalar e Executar

### Pré-requisitos
- **Android Studio:** Versão **2026.2.2** (ou mais recente). Versões como Koala ou Ladybug são antigas demais.
- **Java JDK:** **Java 25** (incluído no Android Studio 2026.2.2).
- **Python:** Versão **3.11** ou mais recente (necessário para a Ponte de Voz local e scripts de hardware).
- **Emulador Android:** Android 10 (API 29) ou superior (ou dispositivo físico Android).
- **Placa ESP32:** Ponto de acesso Wi-Fi / Hotspot a **2,4 GHz** (as placas ESP32 não suportam redes de 5 GHz).
- **Ligação à Internet:** Necessária para a primeira compilação do projeto e para os pedidos de transcrição via Groq API.

---

### 1. Obter o Código Fonte

É obrigatório clonar o ramo `tac/entrega` onde a funcionalidade de voz está implementada:

```bash
git clone -b tac/entrega https://github.com/a047610/GymTracker-TAC.git
cd GymTracker-TAC
```

---

### 2. Executar a Aplicação Android

#### Opção A: Modo Demonstração (Sem Firebase - Configuração Zero)
Se compilar o projeto sem o ficheiro `google-services.json`, o Gradle ativa automaticamente o **Modo Demo**:
- Não necessita de conta Firebase nem de internet para abrir a app.
- Carrega dados fictícios de treino e catálogo de exercícios (`DemoData`).
- *(Nota: Compilou e passou nos testes automatizados, mas nunca foi aberta num aparelho físico.)*

No Windows PowerShell / Prompt de Comandos, execute:
```cmd
.\gradlew.bat installDebug
```
*(Nota: O comando `assembleDebug` apenas compila a APK. Para compilar e instalar no emulador ou dispositivo físico, utilize `installDebug`.)*

#### Opção B: Modo Produção (Com Firebase & Login Google)
Para ativar autenticação real e sincronização no Cloud Firestore:
1. Crie um projeto no [Firebase Console](https://console.firebase.google.com/).
2. Adicione uma app Android no Firebase Console com o nome de pacote `com.example.gymtrackermobile`.
3. Ative os serviços **Authentication** (Email/Password e Google Sign-In) e **Cloud Firestore**.
4. **Registo de SHA-1 (Obrigatório para o Login Google):**
    - Obtenha a impressão digital SHA-1 de debug executando `.\gradlew.bat signingReport`.
    - Registe o valor SHA-1 nas definições da app Android no Firebase Console.
5. Descarregue o ficheiro `google-services.json` atualizado e coloque-o na pasta `app/`:
   ```
   GymTracker-TAC/app/google-services.json
   ```
6. Publique as regras de segurança descritas no ficheiro `firestore.rules`.
7. Compile e instale no emulador ou dispositivo:
   ```cmd
   .\gradlew.bat installDebug
   ```

---

### 3. Executar a Ponte de Voz (Servidor Online no Render ou Local no PC)

#### Opção A: Ponte Online no Render (Sem dependência de PC local)
A ponte de voz pode ser alojada gratuitamente na cloud através do [Render](https://render.com), eliminando a necessidade de ter o PC ligado na mesma rede. *(Nota: No plano Free do Render, o servidor adormece após 15 minutos de inatividade e demora cerca de 21 segundos a responder ao primeiro pedido).*

1. Crie um **Web Service** no Render ligando o repositório GitHub.
2. Configure os seguintes parâmetros de implantação no Render:
   - **Branch:** `tac/entrega` *(obrigatório para carregar a versão correta do código)*
   - **Root Directory:** `ponte`
   - **Build Command:** `pip install -r requirements.txt`
   - **Start Command:** `python ponte.py`
   - **Instance Type:** `Free`
3. Configure as **Environment Variables** no painel do Render:
   - `GROQ_API_KEY`: A sua chave de API da Groq.
   - `TOKEN_APP`: Token de autorização para a app Android *(mínimo de 16 caracteres)*.
   - `CODIGO_PLACA`: Código de identificação da placa ESP32 *(mínimo de 16 caracteres)*.
   *(Nota: A variável `RENDER_EXTERNAL_URL` é criada automaticamente pelo Render).*

#### Opção B: Ponte Local no PC
Para executar a ponte localmente na sua máquina:

1. No terminal, entre na pasta `ponte/`:
   ```cmd
   cd ponte
   python -m venv .venv
   ```
   *(No Windows, se o script `.ps1` estiver bloqueado no PowerShell, execute comandos via `.venv\Scripts\python.exe`.)*

2. Instale as dependências:
   ```cmd
   .venv\Scripts\python.exe -m pip install -r requirements.txt pytest
   ```

3. **Modo Demo Local (Sem Chave Groq):**
   ```cmd
   .venv\Scripts\python.exe ponte.py --demo
   ```
   E noutro terminal para simular frases:
   ```cmd
   .venv\Scripts\python.exe simular.py --texto "Leg Press, 3 séries de 10 repetições com 80 quilos, foi fácil"
   ```

4. **Modo Real Local (Com Chave Groq):**
   Execute `.venv\Scripts\python.exe ponte.py` uma primeira vez para gerar o ficheiro `ponte\.env`, adicione a sua `GROQ_API_KEY` (e garanta que `TOKEN_APP` e `CODIGO_PLACA` têm pelo menos 16 caracteres) e volte a arrancar.

---

### 4. Conectar a App Android e a Placa ESP32 à Ponte

#### Na Aplicação Android
1. Abra a aplicação e aceda ao ecrã **"Registo por voz"** (este ecrã tem de **permanecer aberto** no telemóvel para responder a perguntas de peso e receber os registos).
2. Configure os dados de ligação à ponte:
    - **Se utilizar a Ponte Online no Render:** Insira o URL HTTPS do seu serviço (ex: `https://NOME-DO-SERVICO.onrender.com`).
    - **Se utilizar a Ponte Local no Emulador:** Insira `10.0.2.2:8000` *(o IP `10.0.2.2` aponta para o `localhost` da máquina hospedeira)*.
    - **Se utilizar a Ponte Local num Dispositivo Físico:** Insira o IP local do PC na rede (ex: `192.168.1.5:8000`).
    - **Token de Autorização:** Insira o valor de `TOKEN_APP` (configurado no Render ou no ficheiro `ponte\.env`).

#### Na Placa ESP32 (Firmware XiaoZhi 2.6.0)
Na página de configuração da placa ESP32 (separador Advanced), defina o URL OTA:
- **Com Ponte Online no Render:** `https://NOME-DO-SERVICO.onrender.com/ota/<CODIGO_DA_PLACA>`
- **Com Ponte Local no PC:** `http://<IP_DO_TEU_PC>:8000/ota/<CODIGO_DA_PLACA>`
*(Garantir que a placa está ligada a uma rede Wi-Fi / Hotspot de 2,4 GHz).*

---

## Limites Conhecidos

### Voz
- **Ruído:** Com ruído moderado acertou 18 de 25 números (o mínimo definido era 20) e com ruído forte 1 de 25. O ruído foi simulado, não medido num ginásio.
- **Voz baixa:** A 1/4 do volume acertou 23 de 25 números. A 1/10 já não apanha nenhuma frase.
- **Um peso por frase:** Se disser dois pesos, o segundo perde-se sem aviso.
- **Tudo na mesma frase:** A sensação dita à parte não conta.
- **Palavras não reconhecidas:** "médio", "bastante" e "push ups". "Peso do corpo" diz-se "zero quilos".
- **Nomes em português:** Se a app não conhecer o nome exato ou houver transcrições mal ouvidas, pode sugerir o exercício anterior ("curl sentado" deu Hammer Curls).

### App
- **Destino da voz:** Vai sempre para o treino em curso iniciado há menos tempo.
- **Editar aberto:** Guardar uma edição pode apagar séries que entraram por voz entretanto.
- **Séries planeadas:** A voz junta séries novas, não preenche as que já lá estão.
- **Ecrã aberto:** O ecrã "Registo por voz" na app precisa de estar aberto para processar e responder às perguntas de peso efetuadas pela placa.
- **Regra do peso:** Não vai ao meio termo. Com 70 kg fácil e 80 kg difícil, mantém 80. Não foi validada por um profissional.

### Sistema
- **Ponte Online (Render):** No plano gratuito do Render, o servidor entra em suspensão após 15 minutos de inatividade e demora cerca de 21 segundos a responder ao primeiro pedido (tempo de *cold start*). Se o servidor reiniciar, os registos por confirmar perdem-se, porque o disco do plano gratuito é temporário.
- **Conectividade Hardware:** A placa ESP32 requer obrigatoriamente um ponto de acesso Wi-Fi ou hotspot móvel a 2,4 GHz (redes de 5 GHz não funcionam).
- **Groq grátis:** Cerca de 100 pedidos por dia e 10 por minuto. Há um segundo modelo de reserva.
- **Demo:** Compilou e passou nos testes, mas nunca foi aberta num aparelho.

---

## Uso de Inteligência Artificial

A utilização de ferramentas de Inteligência Artificial no desenvolvimento deste projeto concentrou-se nas seguintes áreas principais:

- **Planeamento e Decisão de Escopo:** Apoio na estruturação inicial do projeto e na avaliação crítica de viabilidade entre as funcionalidades pretendidas e o tempo disponível.
- **Análise Comparativa:** Pesquisa de soluções semelhantes existentes no mercado para identificar oportunidades onde este projeto se pudesse destacar (ex: integração IoT em tempo real com feedback visual no ecrã de hardware e resposta a perguntas de carga).
- **Desenvolvimento da Ponte e Hardware:** Geração e auxílio na escrita de grande parte do código Python utilizado no servidor da ponte (`ponte/`) e na manipulação/geração de assets de imagem para o ecrã do ESP32 (`olhos/`), a partir do repositório de suporte disponibilizado pelo docente.
- **Resolução de Problemas de Ambiente:** Apoio na resolução de dificuldades com a configuração e execução do emulador no Android Studio (conduzindo à decisão de utilizar um dispositivo Android físico dedicado para a realização de testes de desenvolvimento).

---

## Melhorias Futuras

Para evoluções futuras da aplicação e do ecossistema de voz/hardware, identificam-se as seguintes melhorias prioritárias:

- **Sintetização de Voz na Placa (Placa a Falar):** Adicionar síntese de voz (Text-to-Speech) para que a placa ESP32 responda audivelmente ao utilizador em português (ex: pronunciar a carga recomendada), além da legenda no ecrã.
- **Melhoria no Processamento de Séries Planeadas:** Permitir que os comandos de voz preencham séries pré-existentes de um plano de treino em vez de adicionar sempre séries novas no final.
- **Gráficos e Estatísticas Visuais:** Incorporar gráficos interativos de evolução de carga e volume por grupo muscular no ecrã de relatórios da aplicação Android.
- **Persistência no Servidor:** Usar um disco persistente ou uma base de dados externa, para os registos por confirmar resistirem aos reinícios do servidor online.

---

## Testes e Qualidade de Código

> **AVISO IMPORTANTE DE SEGURANÇA:**  
> **NUNCA execute os testes de instrumentação (`connectedAndroidTest`) com um telemóvel pessoal ligado ao computador!**  
> Os testes de instrumentação podem desinstalar a aplicação do dispositivo e apagar a base de dados local com todos os treinos guardados nele. Executar estes testes **exclusivamente num emulador Android**.

### Testes Android (Kotlin)
- **Testes Unitários:**
  ```cmd
  .\gradlew.bat test
  ```
- **Testes de Instrumentação (Apenas em Emulador):**
  ```cmd
  .\gradlew.bat connectedAndroidTest
  ```

### Testes da Ponte de Voz (Python)
- Executar suíte Pytest dentro da pasta `ponte`:
  ```cmd
  cd ponte
  .venv\Scripts\python.exe -m pytest -q
  ```

---

## Regras de Segurança Firestore (`firestore.rules`)

Os dados do utilizador no Firestore estão isolados por `userId`. Cada utilizador só pode ler e escrever nos seus próprios treinos e favoritos:

```javascript
rules_version = '2';
service cloud.firestore {
  match /databases/{database}/documents {
    match /users/{userId} {
      allow read, write: if request.auth != null && request.auth.uid == userId;

      match /workouts/{workoutId} {
        allow read, write: if request.auth != null && request.auth.uid == userId;
      }

      match /favorites/{exerciseId} {
        allow read, write: if request.auth != null && request.auth.uid == userId;
      }
    }
  }
}
```

---

## Autoria e Âmbito Académico

Este projeto foi desenvolvido como projeto prático no âmbito da unidade curricular de **Tópicos Avançados de Computação Móvel (TAC)** do 3.º ano da Licenciatura em Engenharia Informática.

- **Autor:** Romeu Pinto
