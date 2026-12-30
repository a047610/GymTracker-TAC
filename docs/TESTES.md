# Testes

Situação a 29/12/2026. "Auto" são testes que qualquer pessoa pode repetir (ver o [README](../README.md));
"Ensaio" são medições feitas com a placa e com voz verdadeira, por mim.

## Casos principais

| Caso | Tipo | O que se esperava | O que se observou | Prova |
|---|---|---|---|---|
| Frase completa, confirmada na app | normal | grava as séries e a placa mostra "Registado!" | igual | Auto: `VoiceInboxTest.completeRecordIsOnlySavedAfterConfirming`, `test_frase_chega_a_app_e_a_confirmacao_volta_a_placa` |
| "8 com 80" a seguir ao leg press | normal | propõe a série seguinte do mesmo exercício | igual, também com voz | Auto: `VoiceInboxTest.tiredSetsStayInTheSameExercise`; ensaio de 26/12 |
| Falta um campo | falha | não deixa confirmar e diz o que falta | igual | Auto: `VoiceInboxTest.incompleteRecordCannotBeConfirmedUntilFilled` |
| Sem internet na ponte | falha | guarda a voz e transcreve quando a ligação volta | igual | Auto: `test_sem_internet_guarda_a_voz_e_recupera` |
| Pedidos diários da Groq esgotados (100 por modelo) | recuperação | usa o modelo de reserva; se também recusar, guarda a voz | igual com servidor simulado; aconteceu mesmo a 26/12 e um pedido real à reserva foi aceite | Auto: `test_pedidos_esgotados_usam_o_modelo_de_reserva` |
| App fechada, ponte reiniciada | recuperação | a frase continua à espera, uma só vez | igual | Auto: `test_app_fechada_nao_perde_nem_duplica` |
| A confirmação grava, mas o aviso à ponte falha | recuperação | não grava outra vez, só repete o aviso | igual | Auto: `VoiceInboxTest.recordThatComesBackAfterAFailedNoticeIsNotAskedOrSavedAgain` |
| A ponte desliga-se com um registo à espera | recuperação | a app diz que não há ligação; ao voltar, o registo está lá uma só vez | igual, com a ponte verdadeira; aconteceu mesmo de 26 para 28/12, com 14 registos | Auto: `BridgeFailuresTest` |
| A ponte desliga-se no momento de confirmar e a app reabre | recuperação | a série fica gravada uma vez; ao voltar, só repete o aviso | igual, com a ponte verdadeira | Auto: `BridgeFailuresTest` |
| Pedidos sem código, ou com o código errado | segurança | recusados com 401 ou 404 | igual | Auto: `test_sem_codigos_certos_nao_entra`, `RealBridgeTest.wrongTokenIsRefused` |
| Atualizar a app com dados antigos | recuperação | a base passa da versão 4 para a 5 sem perder nada | 9 treinos e 34 séries iguais | Auto: `MigrationTest`; comparação feita no telemóvel |
| Texto sem série ("E aí"), que apareceu em silêncio | falha | não cria registo e pede para repetir | igual, também com os 2 sons do ensaio | Auto: `test_so_passa_uma_serie_ou_uma_pergunta_de_peso`, `test_texto_sem_serie_nao_cria_registo` |
| Dor na última sessão | limite | não propõe peso | igual | Auto: `WeightAdvisorTest.painBeatsEverything` |
| Exercício sem registos | limite | diz que não sabe, não inventa | igual | Auto: `VoiceInboxTest.questionThatCannotBeAnsweredDoesNotInventAWeight` |

O `BridgeFailuresTest` liga e desliga uma cópia da pasta `ponte/`, por isso fica saltado se `PONTE_PASTA` e `PONTE_PYTHON` não
estiverem definidas. Depois de instalar a ponte (ver [ponte/README.md](../ponte/README.md)), na PowerShell, a partir da pasta do projeto:

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
$env:PONTE_PASTA = "$env:TEMP\ponte-teste"
$env:PONTE_PYTHON = "$PWD\ponte\.venv\Scripts\python.exe"
New-Item -ItemType Directory -Force $env:PONTE_PASTA
Copy-Item ponte\*.py $env:PONTE_PASTA
.\gradlew.bat :app:testDebugUnitTest --rerun --tests "*BridgeFailuresTest"
```

## Ensaios com voz

| Ensaio | Resultado | O que se aprendeu |
|---|---|---|
| XiaoZhi original, 10 frases | 0 em 10 certas | estava a ouvir em chinês; não serve em português |
| Ponte própria, as mesmas 10 frases | 8 em 10 certas, 44 de 46 campos | funciona, mas ver o viés abaixo |
| Primeiro registo completo, 3 séries | 1 em 3 certa sem correção; 3 em 3 depois de corrigir no cartão | a confirmação na app é indispensável |
| Texto de ajuda antigo (A), só com nomes (B) e nenhum (C), 12 frases com o mesmo som | A 43, B 42 e C 39 de 44 campos | a vantagem de B não ficou provada; dois critérios definidos antes falharam |
| As mesmas gravações a 1/4 do volume | 23 de 25 números, 11 de 12 frases ouvidas | a frase mais curta deixa de ser ouvida |
| As mesmas gravações a 1/10 e a 1/20 do volume | 0 de 12 frases ouvidas | há um volume mínimo fixo; com voz tão baixa, é preciso falar mais perto |
| Ruído sintético, voz 10 dB acima | 18 de 25 números, 5 a mais (o mínimo definido antes era 20 e 1) | falhou: com ruído assim, só com confirmação |
| Ruído sintético, voz e ruído iguais (0 dB) | 1 de 25 números | não funciona; o filtro recusou 10 das 12 frases em vez de criar cartões errados |
| Placa e app outra vez, uso livre, 28/12 | registos, perguntas e recuperação funcionaram; a resposta lia-se mal no ecrã e várias frases precisaram de correção no cartão | ver "Ensaio de 28/12", abaixo |

**O primeiro registo completo contrariou o ensaio dos 8 em 10.** O texto de ajuda enviado à transcrição tinha uma frase de exemplo com
"3 séries de 12 repetições com 22,5 quilos, foi fácil", e o serviço devolveu-a como se tivesse sido dita. Isto
também pode ter ajudado o ensaio dos 8 em 10, onde três frases (1, 8 e 10) tinham números iguais ou próximos.
A correção está em `ponte/fala.py` (o vocabulário só tem nomes) e nos testes de `ponte/test_ponte.py`; o efeito
foi medido no ensaio seguinte, com voz mais alta do que a do erro, por isso não repetiu a mesma condição.

Nesse ensaio falharam dois dos cinco critérios: B ficou um campo abaixo de A, e 2 sons sem fala criaram registos ("E aí").
Das 12 frases, a app leu bem 10 com B. As duas falhas de B na contagem são "duas" em vez de 2 e o plural
"Agachamentos", que a ferramenta não reconhece como iguais.

**Ensaio de 28/12: texto cortado.** O registo ficou certo (leg press, 1 x 10, 85 kg, fácil) e a app propôs 87,5 kg, mas eu
li 80 na placa. A resposta, "Leg Press: experimenta 87,5 kg.", tem 31 letras, e a placa só tem uma linha no fundo de um
ecrã redondo. A ponte passou a mostrar primeiro "Sobe: 87,5 kg", depois o exercício e depois a razão. Está em
`para_a_placa`, em `ponte/ponte.py`. Repeti a pergunta e confirmei que "Sobe: 87,5 kg" se lê inteiro. Auto:
`test_o_peso_aparece_primeiro_e_cabe_no_ecra_da_placa`, que só conta letras.

**Ensaio de 28/12: frases ditas à vontade.** Não foi um ensaio com frases definidas antes, por isso não dá uma percentagem.

| O que a ponte ouviu | O que aconteceu |
|---|---|
| "Fiz agora 3 séries na shoulder press com 70kg, eu fui médio.", com a app fechada | a ponte guardou a frase e a placa avisou; ao abrir a app, foi completada e confirmada. "Médio" não é uma sensação conhecida |
| "Fiz uma série de 10 push ups." | "push ups" não encontra "Pushups" no catálogo; descartada |
| "fiz 10 flexões com 0 kg" | exercício e 0 kg certos; faltaram as repetições, porque só "10 repetições" ou "uma série de 10" são lidas |
| "10 repetições." e "Com 80 quilos.", para completar o cartão anterior | nos dois casos, a app abriu um segundo cartão |
| "Curl martelo, uma série de 10 com 15 kg. Foi bom.", com a app fechada | guardada na ponte, depois completa e confirmada num treino criado e iniciado à mão |
| "8 com 12, agora já foi muito difícil.", a seguir a um curl martelo | repetições, peso e sensação certos; "já" foi tomado por nome de exercício e a app não sugeriu o anterior |
| "8 com 12 foi difícil.", a seguir a um curl martelo | cartão completo: Hammer Curls, série 4 |
| "Curl sentado com halteres, uma série de 10 com 10 kg. Foi fácil.", 40 s depois | **falhou**: bem transcrita, mas a app sugeriu Hammer Curls em vez de Seated Dumbbell Curl, porque os dois têm "curl" |
| "Dumb curl incline, uma série de 10 repetições com 25 kg.", com a app fechada | o nome em inglês saiu trocado na transcrição; números certos; guardada, completada e confirmada na app |
| "Fiz 3 séries de incline inner biceps curl de 3 repetições com 5kg.", com a app fechada | nome em inglês bem transcrito; guardada e confirmada na app |
| "Foi difícil.", dito à parte | sem números, a ponte recusou e pediu para repetir; a sensação tem de ir na frase da série |
| "Deixe repetições." | engano da transcrição; sem números, a ponte recusou e pediu para repetir |

**Treino criado à mão com voz, 28/12.** Criei e iniciei um treino com 6 exercícios, registei 6 frases por voz, acrescentei
séries à mão no editor e concluí-o. Conferido depois numa cópia da base da app: as 8 séries ditas por voz estão nesse treino, uma
só vez cada uma, e nenhuma se perdeu com as edições feitas entretanto. As séries planeadas dos exercícios registados só por voz
ficaram por preencher, com 0 kg.

## Ponte online, 29/12

A mesma ponte, no Render, com `https`. As horas e os textos foram lidos no registo da placa, por USB.

| Hora | Caso | O que se esperava | O que se observou |
|---|---|---|---|
| 17:17 | a placa pede a configuração | o servidor responde | **falhou**: o endereço escrito na placa acabava em `.onrender`, sem `.com`, e o nome não existe |
| 17:20 a 17:25 | o mesmo, com o `.com` | pedido aceite | **falhou**: 404 em 6 tentativas. A ligação cifrada já funcionava; o fim do endereço não era aceite |
| 17:28 | o mesmo, com o endereço corrigido outra vez | pedido aceite | igual |
| 17:28 | toque para falar | ligação `wss` aberta | igual, em 1,7 s |
| 17:29 | "Leg press, 3 séries de 10 com 80 quilos, foi fácil" | cartão completo | igual: "Leg Press, 3x10, 80 kg, fácil. Confirma na app." |
| 17:29 | confirmar na app | a placa mostra "Registado!" | igual |
| 17:30 | perguntar o peso do leg press | a placa responde com o peso | **falhou**: a transcrição deu "Que peso uso na lei que preço." A placa mostrou "Guardado. Abre a app para confirmar." e, 8 s depois, "Pergunta outra vez com o nome completo." |
| 17:30 | a mesma pergunta, repetida duas vezes | a placa responde com o peso | **falhou** as duas vezes: a transcrição deu "Que peso uso no leque press?" e a app respondeu "Não sei qual é o exercício." Não inventou um peso |
| 17:30 | desligar a conversa e voltar a ligar | nova ligação `wss` | igual, em 1,7 s |
| 17:31 | a mesma pergunta, à quarta vez | a placa responde com o peso | igual: bem transcrita, e a placa mostrou "Sobe: 82,5 kg" 2,4 s depois do texto |
| 17:32 | "Curl martelo com 15 kg foi difícil", sem a app responder a tempo | guarda a frase e avisa | igual: "Guardado. Abre a app para confirmar."; 13 s depois, "Registado!" |
| 17:37 | placa e telemóvel da app no hotspot de outro telemóvel, com a ponte do PC desligada | a placa liga-se e a ponte aceita-a | igual; às 17:38 reiniciou e voltou a ligar-se sozinha |
| 17:38 | no hotspot e com a app fechada: uma série de EZ bar curl, 8 repetições com 15 kg, fácil | guarda a frase e, ao abrir a app, grava depois de confirmar | igual, mas com o nome mal transcrito ("S bar curl biceps"): escolhi "EZ bar curl" no cartão antes de confirmar; "Registado!" 14 s depois |
| 17:45 | nova ligação para falar | a placa liga-se | **falhou**: "Unable to connect" ao fim de 9 s, antes de chegar à ponte; causa não provada. Depois de reiniciar a placa, voltou a ligar-se |
| 17:46 e 17:47 | perguntar o peso do dumbbell bench press e do leg press | diz que não sabe, ou propõe o peso | "Ainda não tenho séries com peso deste exercício." e "Sobe: 82,5 kg" |
| 17:49 | três perguntas de peso, sem a app responder em 3 s | a resposta completa aparece quando a app a der | **falhou em parte**: a placa só mostrou "Da última vez, 70 kg foi bom.", sem o peso proposto nem o exercício |
| 17:52 | "Que peso uso no bench press?", com a app atrasada | resposta completa | **falhou em parte**: só "Da última vez, 25 kg foi bom." |
| 17:53 | peso do hammer curl (duas vezes) e do machine press | a placa responde com o peso | **falhou**: a app não respondeu enquanto a conversa esteve aberta |
| 17:55 e 17:56 | "Que peso uso no curl martelo?", primeiro com a app atrasada e depois a responder a tempo | resposta completa nas duas | **falhou em parte** à primeira (só a razão); à segunda, "Mantém: 15 kg", "Hammer Curls" e a razão |
| 17:56 | "Que peso uso no machine press?" | resposta completa | igual: "Mantém: 25 kg", "Machine Bench Press" e a razão |
| 17:56 | perguntar o peso de um exercício que saiu "ázia barcarla" | a placa responde com o peso | **falhou** na transcrição; a app respondeu "Não sei qual é o exercício." |
| 17:57 | peso do leg press, transcrito "Que pesoso no leg press." | a placa responde com o peso | igual: "Sobe: 82,5 kg", "Leg Press" e a razão |
| 18:19 | ligar a placa depois de 21 min sem conversas, com a app fechada | a ponte acorda e aceita a placa | igual, à primeira: a resposta chegou 21,4 s depois de a placa ter rede; com a ponte acordada demorava cerca de 2 s |
| 18:20 | "Leg press, uma série de 10 com 80 kg, foi fácil", com a app fechada | guarda a frase e grava depois de confirmar | igual: "Guardado. Abre a app para confirmar."; 23 s depois, "Registado!" |
| 18:20 e 18:21 | "Que peso uso no leg press?", três vezes, com o ecrã "Registo por voz" aberto | resposta completa nas três | igual: 3 em 3, com "Sobe: 82,5 kg" ao fim de 2,5 s, 0,9 s e 0,7 s, o exercício e a razão |

**Resumo da pergunta do peso, 29/12, das 17:30 às 17:58: 18 perguntas transcritas.**

| Resultado (em algumas, com a app fora do ecrã "Registo por voz") | Perguntas |
|---|---|
| Resposta certa: 5 com o peso e 1 "Ainda não tenho séries" | 6 |
| App atrasada: só a razão, sem o peso | 5 |
| App sem responder durante a conversa | 3 |
| Nome do exercício mal transcrito | 4 |

Nas 5 que mostraram o peso, a app respondeu em 0,7 a 2,4 s. Das 6 perguntas sobre o leg press, 3 tiveram o nome mal transcrito e as outras 3 foram respondidas.

Em algumas destas 18 perguntas, eu não tinha a app no ecrã "Registo por voz". Não sei em quais, por isso estes números não medem a pergunta feita nas condições certas. Repetida depois com esse ecrã aberto, deu a resposta completa em 3 de 3 perguntas, todas sobre o leg press. A pergunta deve ser feita com o ecrã "Registo por voz" aberto. Não estão contadas as vezes em que a placa disse "Não percebi. Repete, por favor.", porque o registo não diz o que foi dito.

Os dois primeiros erros foram do endereço escrito na placa, não da ponte. O 404 também mostra que a ponte recusa pedidos com um endereço errado.

Testes automáticos do modo online: 10 em `ponte/test_ponte.py`, no total de 35. Cobrem as chaves em falta, os códigos errados repetidos, a passagem a `wss`, uma só placa ligada e o limite diário.

## Limites da instalação de teste

- Com a ponte no PC, a ligação entre a placa, a ponte e a app é `http`, sem cifra: só para uma rede local de testes.
- A ponte no PC não arranca sozinha. A 26/12 o PC reiniciou e ela ficou parada até 28/12; os 14 registos à espera não se perderam.

## Por testar

- Ponte online: perguntar o peso com a placa no hotspot.
- Ponte online: o serviço reiniciar com frases por confirmar. Pelo código, perdem-se.
- Dois pesos na mesma frase: a app lê só o primeiro e não avisa. Encontrado a 28/12, a partir de uma pergunta minha, e
  confirmado a ler o código; ainda não há teste automático.
- Palavras desconhecidas junto ao nome do exercício ("bastante", "médio"): confirmado a ler o código, sem teste automático.
- Com voz, "flexões, uma série de 10 com zero quilos", que pelo código dá um cartão completo. "Peso do corpo" não é percebido.
- Confirmar por voz com o mesmo treino aberto em "Editar": pelo código, guardar a edição apaga essa série. Não há teste
  automático.
- O efeito da correção do texto de ajuda com voz baixa, que foi quando o erro apareceu.
- O modelo de reserva: só com uma frase, sem medir se acerta tanto como o principal.
- Um ginásio verdadeiro: o ruído dos ensaios foi gerado no computador (ruído rosa e pancadas metálicas).
- Várias pessoas e descansos com a duração real.
- A versão de demonstração num aparelho: compila e passa nos testes, mas ainda não foi vista.
  O ecrã do resumo já foi aberto num telemóvel com Android 12, a 26/12.
- Resposta falada na placa: ficou fora da entrega. A voz sintética só foi ouvida no computador e percebia-se mal nas frases curtas.
