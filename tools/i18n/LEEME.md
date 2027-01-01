# Traducciones con IA (fr, pt, de, it, ja, ko, zh-Hans)

- `t01.tsv` … `t07.tsv`: una fila por texto: `clave<TAB>fr<TAB>pt<TAB>de<TAB>it<TAB>ja<TAB>ko<TAB>zh`.
  Arreglos como `clave[0]`, plurales como `clave{one}`. Apóstrofos y comillas normales: `armar.py` los escapa.
- `es.json`: textos del español base (regenerarlo con `extraer.py` cuando cambie `values/strings.xml`).
- `python3 armar.py --estado`: revisa huecos (`%1$s`, `%d`…) y cuenta; `python3 armar.py` regenera
  `values-fr`, `values-pt`, `values-de`, `values-it`, `values-ja`, `values-ko`, `values-b+zh+Hans`.
- Texto nuevo en español: regenera `es.json`, agrega su fila a un `.tsv` y corre `armar.py`.
  Si falta, ese texto sale en español en esos idiomas (no truena).
- NO se traducen a propósito: `voz_*` (la voz del recorrido es siempre en español, en todos los idiomas, inglés incluido), lo que va en correos/PDF a
  Metrobús/SITRAMYTEM (se arma con `Idiomas.espanol()`), el panel admin, la simulación y nombres propios.
