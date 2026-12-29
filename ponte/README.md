# Ponte de voz

Liga a placa (firmware XiaoZhi 2.6.0, sem alterações) à app GymTracker.

```
placa --voz (Opus)--> ponte --texto--> app --resultado--> ponte --olhos e legenda--> placa
```

A ponte ouve, transcreve e guarda. Quem interpreta o treino é a app.

| Ficheiro | O que faz |
|---|---|
| `ponte.py` | servidor: ligação da placa e pedidos da app |
| `fala.py` | descodifica o som, deteta o fim da frase e pede a transcrição em português |
| `armazem.py` | guarda os registos em SQLite, para nada se perder |
| `simular.py` | faz de placa, para repetir a demonstração sem ESP32 |
| `comparar.py` | passa as mesmas gravações por três vocabulários e mostra os erros de cada um |
| `test_ponte.py` | testes automáticos |

## Instalar (Windows, PowerShell)

```powershell
cd ponte
python -m venv .venv
.venv\Scripts\pip install -r requirements.txt pytest
.venv\Scripts\python -m pytest -q
```

## Demonstração sem placa e sem chave

```powershell
.venv\Scripts\python ponte.py --demo
# noutra janela
.venv\Scripts\python simular.py --texto "Leg press, 3 séries de 10 com 80 quilos, foi fácil"
```

## Com a placa

1. Arranca `ponte.py` uma vez: cria o ficheiro `.env` com códigos aleatórios.
2. Escreve a tua chave da Groq em `GROQ_API_KEY=` no `.env` e volta a arrancar.
3. Na página de Wi-Fi da placa, separador Advanced, põe em "OTA URL":
   `http://IP-DO-PC:8000/ota/CODIGO_PLACA`
4. Toque curto no BOOT e fala.

O `.env` e a pasta `dados/` estão no `.gitignore`.

## Comparar vocabulários

O serviço de transcrição aceita um texto de ajuda. Se o texto tiver números, com som fraco
ele devolve esses números como se tivessem sido ditos. Para medir isso com gravações:

```powershell
.venv\Scripts\python ponte.py --guardar-som C:\pasta\fora\do\repositorio
.venv\Scripts\python comparar.py C:\pasta\fora\do\repositorio
```

A primeira execução do `comparar.py` cria `esperado.csv` nessa pasta, para preencher com o que
foi mesmo dito em cada ficheiro. A segunda faz a comparação e guarda `resultado.csv`.

## Pedidos da app

Todos levam `Authorization: Bearer TOKEN_APP`.

| Pedido | Corpo | Para quê |
|---|---|---|
| `GET /registos` | | registos à espera: `[{id, texto, criadoEm}]` |
| `POST /registos/{id}/leitura` | `{resumo, completo}` | mostrar na placa o que a app percebeu (até 3 s) |
| `POST /registos/{id}/estado` | `{estado, mensagem}` | `confirmado` ou `rejeitado`; repetir não tem efeito |

## Limites conhecidos

- A ligação é `http`/`ws`, sem cifra: usar só numa rede de confiança. Os códigos impedem
  pedidos de estranhos, mas não escondem o conteúdo de quem escute a rede.
- O plano gratuito da Groq aceita 10 pedidos por minuto e 100 por dia, contados por modelo. Quando o
  `whisper-large-v3` se esgota, a ponte tenta o `whisper-large-v3-turbo`, que não foi avaliado nos ensaios.
  Se esse também recusar, a voz fica guardada e é transcrita mais tarde.
- Texto sem nenhum número, e que não seja uma pergunta de peso, não cria registo: a placa pede para repetir.
- A voz é enviada para a Groq. Em disco só fica enquanto não houver transcrição, a não ser
  que se use `--guardar-som`.
- A frase acaba ao fim de 2 s de pausa. Se a sensação vier mais tarde, chega como outra frase.
- Com muito ruído variável, a frase só acaba ao fim de 15 s.
