# Olhos da placa

`olhos.py` desenha as 9 animações desta pasta e junta-as aos ficheiros originais do XiaoZhi (letra e modelos de voz).

Para repetir:

1. Descarregar `v2.6.0_waveshare-esp32-s3-touch-amoled-1.75c.zip` da release v2.6.0 do
   [XiaoZhi](https://github.com/78/xiaozhi-esp32/releases/tag/v2.6.0) e extrair o `merged-binary.bin`.
2. Com o Pillow 13.0.0 instalado (`python -m pip install Pillow==13.0.0`), correr nesta pasta:

```powershell
python olhos.py merged-binary.bin pasta-de-saida
```

A pasta de saída fica com os mesmos GIF e com um `assets.bin`. Esse ficheiro não está no repositório, porque inclui
ficheiros de terceiros.
