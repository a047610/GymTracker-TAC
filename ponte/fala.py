"""Do som ao texto: descodifica Opus, deteta o fim da frase e transcreve em português."""
import array
import collections
import io
import math
import wave

import aiohttp
import av

TAXA = 16000          # amostras por segundo que a placa envia
QUADRO_S = 0.06       # cada pacote Opus da placa tem 60 ms
SILENCIO_S = 1.2      # pausa que termina a frase
MINIMO_S = 0.4        # menos do que isto é um estalido, não é fala
MAXIMO_S = 15.0       # com muito ruído nunca há pausa: corta aqui

URL_GROQ = "https://api.groq.com/openai/v1/audio/transcriptions"
MODELO = "whisper-large-v3"
VOCABULARIO = (
    "Registo de treino no ginásio: leg press, curl martelo, curl hammer, supino com barra, "
    "agachamento, peso morto, puxada à frente, remada sentada, elevações laterais, "
    "extensão de tríceps. 3 séries de 12 repetições com 22,5 quilos, foi fácil, bom, difícil."
)


class SemTranscricao(Exception):
    """O serviço de transcrição falhou: a voz fica guardada e tenta-se mais tarde."""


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
        self.reiniciar()

    def reiniciar(self):
        self.som = []
        self.falado = 0.0
        self.calado = 0.0

    def ha_voz(self, v):
        self.volumes.append(v)
        if len(self.volumes) < 5:         # ainda não conhece o ruído
            return False
        ruido = sorted(self.volumes)[len(self.volumes) // 10]
        return v > max(300.0, ruido * 2.5)

    def juntar(self, pcm):
        """Recebe um pacote. Devolve o áudio completo quando a frase acaba, senão None."""
        duracao = len(pcm) / 2 / TAXA
        self.som.append(pcm)
        if self.ha_voz(volume(pcm)):
            self.falado += duracao
            self.calado = 0.0
        else:
            self.calado += duracao
        if self.falado == 0.0:
            self.som = self.som[-16:]     # guarda 1 s antes da voz, para não cortar o início
            return None
        if self.calado < SILENCIO_S and len(self.som) * duracao < MAXIMO_S:
            return None
        frase, falado = b"".join(self.som), self.falado
        self.reiniciar()
        return frase if falado >= MINIMO_S else None


def para_wav(pcm):
    ficheiro = io.BytesIO()
    with wave.open(ficheiro, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(TAXA)
        w.writeframes(pcm)
    return ficheiro.getvalue()


async def transcrever(sessao, wav, chave, url=URL_GROQ):
    """Devolve o texto, ou "" se não havia fala percetível."""
    form = aiohttp.FormData()
    form.add_field("file", wav, filename="frase.wav", content_type="audio/wav")
    form.add_field("model", MODELO)
    form.add_field("language", "pt")
    form.add_field("prompt", VOCABULARIO)
    form.add_field("temperature", "0")
    form.add_field("response_format", "verbose_json")
    try:
        async with sessao.post(
            url,
            data=form,
            headers={"Authorization": f"Bearer {chave}"},
            timeout=aiohttp.ClientTimeout(total=15),
        ) as r:
            if r.status == 429 or r.status >= 500:
                raise SemTranscricao(f"HTTP {r.status}")
            if r.status != 200:
                # Chave errada ou pedido inválido: repetir não resolve, mas a voz não se perde.
                raise SemTranscricao(f"HTTP {r.status}: confirma a GROQ_API_KEY")
            dados = await r.json()
    except (aiohttp.ClientError, TimeoutError) as erro:
        raise SemTranscricao(type(erro).__name__) from erro
    partes = dados.get("segments") or []
    if partes and all(p.get("no_speech_prob", 0) > 0.6 for p in partes):
        return ""
    return dados.get("text", "").strip()
