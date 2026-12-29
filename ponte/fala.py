"""Do som ao texto: descodifica Opus, deteta o fim da frase e transcreve em português."""
import array
import collections
import io
import logging
import math
import re
import unicodedata
import wave

import aiohttp
import av

TAXA = 16000          # amostras por segundo que a placa envia
QUADRO_S = 0.06       # cada pacote Opus da placa tem 60 ms
SILENCIO_S = 2.0      # pausa que termina a frase
VOZ_MINIMA = 80.0     # volume abaixo do qual nunca é voz
MINIMO_S = 0.4        # menos do que isto é um estalido, não é fala
MAXIMO_S = 15.0       # com muito ruído nunca há pausa: corta aqui

URL_GROQ = "https://api.groq.com/openai/v1/audio/transcriptions"
MODELO = "whisper-large-v3"
RESERVA = "whisper-large-v3-turbo"     # só quando o principal esgota os pedidos
# Só nomes de exercícios: com som fraco, o Whisper devolve o que aqui estiver como se fosse fala.
VOCABULARIO = (
    "Leg press, curl martelo, curl hammer, supino com barra, agachamento, peso morto, "
    "puxada à frente, remada sentada, elevações laterais, extensão de tríceps."
)
VOZ_CURTA_S = 0.6
log = logging.getLogger("ponte")


class SemTranscricao(Exception):
    """O serviço de transcrição falhou: a voz fica guardada e tenta-se mais tarde."""


class LimiteAtingido(SemTranscricao):
    """O plano gratuito não aceita mais pedidos a este modelo por agora."""


class Descodificador:
    def __init__(self):
        self.codec = av.CodecContext.create("libopus", "r")
        self.codec.sample_rate = TAXA
        self.codec.layout = "mono"
        self.conversor = av.AudioResampler(format="s16", layout="mono", rate=TAXA)

    def pcm(self, pacote):
        som = b""
        for quadro in self.codec.decode(av.Packet(pacote)):
            for parte in self.conversor.resample(quadro):
                som += bytes(parte.planes[0])[: parte.samples * 2]
        return som


def volume(pcm):
    amostras = array.array("h", pcm)
    return math.sqrt(sum(a * a for a in amostras) / len(amostras)) if amostras else 0.0


class DetetorDeFrase:
    """Descobre onde a frase acaba, comparando o volume com o ruído de fundo.

    O ruído é o décimo mais baixo dos volumes dos últimos 6 s: mesmo a falar há pequenas pausas,
    por isso esses valores são quase só ginásio.
    """

    def __init__(self):
        self.volumes = collections.deque(maxlen=100)
        self.nota = ""                    # porque acabou a última frase, para o registo
        self.reiniciar()

    def reiniciar(self):
        self.som = []
        self.falado = 0.0
        self.calado = 0.0
        self.pico = 0.0

    def limiar(self):
        ruido = sorted(self.volumes)[len(self.volumes) // 10]
        return max(VOZ_MINIMA, ruido * 2.0)

    def juntar(self, pcm):
        """Recebe um pacote. Devolve o áudio completo quando a frase acaba, senão None."""
        duracao = len(pcm) / 2 / TAXA
        v = volume(pcm)
        self.volumes.append(v)
        self.som.append(pcm)
        # Com menos de 5 pacotes ainda não conhece o ruído.
        if len(self.volumes) >= 5 and v > self.limiar():
            self.falado += duracao
            self.calado = 0.0
            self.pico = max(self.pico, v)
        else:
            self.calado += duracao
        if self.falado == 0.0:
            self.som = self.som[-16:]     # guarda 1 s antes da voz, para não cortar o início
            return None
        if self.calado >= SILENCIO_S:
            return self.terminar("pausa")
        if len(self.som) * duracao >= MAXIMO_S:
            return self.terminar("limite de tempo")
        return None

    def sem_pacotes(self, segundos):
        """A placa pode deixar de enviar som quando há silêncio: esse tempo também é pausa."""
        if self.falado and self.calado + segundos >= SILENCIO_S:
            return self.terminar("silêncio da placa")
        return None

    def terminar(self, motivo):
        frase, falado = b"".join(self.som), self.falado
        aceite = falado >= MINIMO_S
        if falado:
            self.nota = (f"{motivo}; voz {falado:.1f}s de {len(frase) / 2 / TAXA:.1f}s; "
                         f"pico {self.pico:.0f}, limiar {self.limiar():.0f}"
                         + ("" if aceite else "; IGNORADA por ser curta"))
        self.reiniciar()
        return frase if aceite else None


def reforcar(pcm):
    """Sobe o volume de uma voz baixa, no máximo 10 vezes, sem distorcer."""
    amostras = array.array("h", pcm)
    maximo = max(map(abs, amostras), default=0)
    if not 0 < maximo < 16000:
        return pcm
    ganho = min(10.0, 16000 / maximo)
    return array.array("h", (int(a * ganho) for a in amostras)).tobytes()


def para_wav(pcm):
    ficheiro = io.BytesIO()
    with wave.open(ficheiro, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(TAXA)
        w.writeframes(pcm)
    return ficheiro.getvalue()


def segundos_de_voz(wav):
    """Quanto tempo do ficheiro está claramente acima do ruído de fundo."""
    with wave.open(io.BytesIO(wav)) as w:
        pcm = w.readframes(w.getnframes())
    passo = int(TAXA * QUADRO_S) * 2
    volumes = [volume(pcm[i:i + passo]) for i in range(0, len(pcm) - passo + 1, passo)]
    if not volumes:
        return 0.0
    limiar = max(sorted(volumes)[len(volumes) // 10] * 2, max(volumes) * 0.15)
    return sum(v > limiar for v in volumes) * QUADRO_S


def medidas(dados):
    """O pior valor de cada medida de confiança que o serviço devolve (None se não vier)."""
    partes = dados.get("segments") or []

    def pior(campo, escolher):
        valores = [p[campo] for p in partes if p.get(campo) is not None]
        return escolher(valores) if valores else None

    return {
        "sem_fala": pior("no_speech_prob", min),      # só conta se todas as partes o disserem
        "confianca": pior("avg_logprob", min),
        "repeticao": pior("compression_ratio", max),
    }


NUMEROS = (
    "zero|uma?|dois|duas|tres|quatro|cinco|seis|sete|oito|nove|dez|onze|doze|treze|quatorze|catorze|quinze|"
    "dez[ae]sseis|dez[ae]ssete|dezoito|dez[ae]nove|vinte|trinta|quarenta|cinquenta|sessenta|setenta|oitenta|"
    "noventa|cem|cento|duzentos|trezentos|quatrocentos|quinhentos"
)
NUMERO = rf"(?:{NUMEROS})(?: e (?:{NUMEROS}))*"
# Um número por extenso só conta com unidade ou ligado a outro: "um treino de cada sete" não é uma série.
SERIE = re.compile(
    rf"\b{NUMERO}(?: e mei[oa])? (?:kgs?|quilos?|kilos?|quilogramas?|series?|sets?|repeticoes|repeticao|reps?|vezes)\b"
    rf"|\b{NUMERO} (?:com|x|por|de|contra) {NUMERO}\b"
)
# A mesma pergunta que a app reconhece em WeightQuestion.kt.
PERGUNTA = re.compile(
    r"\b(?:(?:que|quanto|qual)(?: e)?(?: o)? peso|quantos (?:kg|quilos?|kilos?)"
    r"|quanto (?:uso|ponho|meto|levanto|pego)\b)"
)


def serve_para_a_app(texto):
    """Só vale a pena mostrar à app uma série, que tem sempre algum número, ou uma pergunta de peso."""
    if any(c.isdigit() for c in texto):
        return True
    plano = "".join(c for c in unicodedata.normalize("NFD", texto.lower()) if not unicodedata.combining(c))
    plano = " ".join(re.findall(r"[a-z]+", plano))
    return bool(SERIE.search(plano) or PERGUNTA.search(plano))


def motivo_para_rejeitar(texto, m, voz_s):
    """Só casos claros. Os limites ainda não foram afinados com gravações (ver comparar.py)."""
    if not any(c.isalnum() for c in texto):
        return "sem palavras"
    if m["sem_fala"] is not None and m["sem_fala"] > 0.6:
        return "o serviço diz que não há fala"
    if m["repeticao"] is not None and m["repeticao"] > 2.4:
        return "texto repetido"
    if voz_s < VOZ_CURTA_S and m["confianca"] is not None and m["confianca"] < -1.0:
        return "voz curta e pouca confiança"
    if not serve_para_a_app(texto):
        return "sem números nem pergunta"
    return None


async def transcrever(sessao, wav, chave, url=URL_GROQ):
    """Devolve o texto, ou "" se não havia fala percetível."""
    modelo = MODELO
    try:
        dados = await pedir(sessao, wav, chave, url)
    except LimiteAtingido:
        modelo = RESERVA
        dados = await pedir(sessao, wav, chave, url, modelo=RESERVA)
    texto, m, voz_s = dados.get("text", "").strip(), medidas(dados), segundos_de_voz(wav)
    motivo = motivo_para_rejeitar(texto, m, voz_s)
    log.info("medidas (%s): voz %.1fs %s%s", modelo, voz_s,
             " ".join(f"{k}={v:.2f}" for k, v in m.items() if v is not None),
             f"; REJEITADO ({motivo}): {texto}" if motivo else "")
    return "" if motivo else texto


async def pedir(sessao, wav, chave, url=URL_GROQ, vocabulario=VOCABULARIO, modelo=MODELO):
    """Faz o pedido e devolve a resposta completa do serviço."""
    form = aiohttp.FormData()
    form.add_field("file", wav, filename="frase.wav", content_type="audio/wav")
    form.add_field("model", modelo)
    form.add_field("language", "pt")
    if vocabulario:
        form.add_field("prompt", vocabulario)
    form.add_field("temperature", "0")
    form.add_field("response_format", "verbose_json")
    try:
        async with sessao.post(
            url,
            data=form,
            headers={"Authorization": f"Bearer {chave}"},
            timeout=aiohttp.ClientTimeout(total=15),
        ) as r:
            if r.status == 429:
                raise LimiteAtingido("HTTP 429: pedidos esgotados")
            if r.status >= 500:
                raise SemTranscricao(f"HTTP {r.status}")
            if r.status != 200:
                # Chave errada ou pedido inválido: repetir não resolve, mas a voz não se perde.
                raise SemTranscricao(f"HTTP {r.status}: confirma a GROQ_API_KEY")
            return await r.json()
    except (aiohttp.ClientError, TimeoutError) as erro:
        raise SemTranscricao(type(erro).__name__) from erro
