# Propuesta de diseño y funcionalidades para el VTT

## Paleta y estilo

Se proponen dos direcciones visuales. La primera es la recomendada para un VTT de D&D: tiene una apariencia seria, resulta cómoda para sesiones largas y permite que el mapa sea el protagonista.

### Opción 1 — «Grimorio Arcano» (recomendada)

Estética oscura con matices violetas, texto color pergamino y acentos dorados. Evoca una mesa de juego mágica sin recurrir al típico estilo rojo y negro de otros VTT.

#### Variables CSS

```css
:root {
  /* Fondos */
  --bg-base:        #15121c;
  --bg-surface:     #1e1a29;
  --bg-elevated:    #2a2338;
  --bg-hover:       #332b45;

  /* Bordes */
  --border:         #3a3050;
  --border-strong:  #55467a;

  /* Texto */
  --text-primary:   #ece6d9; /* pergamino */
  --text-secondary: #a89bbd;
  --text-muted:     #6f6384;

  /* Acento arcano */
  --accent:         #a78bfa;
  --accent-hover:   #bda4ff;
  --accent-strong:  #8b5cf6;

  /* Semánticos */
  --gold:           #e0b45c; /* turno, acciones importantes */
  --blood:          #d64545; /* daño, borrar, peligro */
  --success:        #57b584; /* curar, éxito */
  --warning:        #e0a23c;
  --hp:             #6bc286;
  --ca:             #6fa8dc;

  /* Sombras */
  --shadow-sm: 0 1px 3px rgba(0, 0, 0, 0.35);
  --shadow-md: 0 4px 12px rgba(0, 0, 0, 0.45);
  --shadow-glow:
    0 0 0 1px var(--border-strong),
    0 0 20px rgba(167, 139, 250, 0.25);
}
```

#### Tipografía

- **Títulos** (nombre de partida y secciones de ficha): Cinzel o Cormorant Garamond, con serifa clásica.
- **Cuerpo de la interfaz**: Inter o IBM Plex Sans.
- **Números, tiradas, dados y códigos de partida**: JetBrains Mono o IBM Plex Mono. Al ser monoespaciadas, facilitan la lectura y alineación de cifras.

#### Reglas de estilo

- Usar radios de esquina pequeños, de `4–6px`. Las esquinas demasiado redondeadas pueden hacer que el VTT parezca una aplicación móvil en lugar de una mesa de juego.
- Aplicar bordes sutiles de `1px solid var(--border)` en la mayoría de los componentes. Reservar el borde fuerte para elementos activos o con foco.
- El **turno actual** y las acciones importantes (tirar dados o terminar un combate) deben destacarse con `--gold`.
- Las tiradas de daño y los elementos de peligro deben usar `--blood`; las acciones de curación y los resultados positivos, `--success`.
- Los **tokens** deben tener un aro del color de su propietario. El color puede asignarse a cada jugador al unirse a la partida.
- Mantener la rejilla del mapa con una opacidad de `0.08–0.12` para que no compita visualmente con el mapa.
- La ficha de personaje puede tener un fondo ligeramente texturizado: un tono pergamino (`#ece6d9`) al 3 % de opacidad sobre `--bg-surface`, para diferenciarla del resto del HUD.

### Opción 2 — «Taberna de Medianoche»

Una estética más cálida y terrenal, con marrones profundos, ámbar y verde bosque. Es una alternativa para reducir la sensación de interfaz gamer violeta.

```css
:root {
  --bg-base: #1a1410;
  --bg-surface: #231a13;
  --bg-elevated: #2f2318;

  --border: #4a3623;
  --border-strong: #6b4d30;

  --text-primary: #f0e3cc;
  --text-secondary: #b89c76;

  --accent: #d98b3a;
  --gold: #e8c268;

  --blood: #b83a2f;
  --success: #6f9e5c;
}
```

**Recomendación:** elegir una sola dirección visual y mantenerla en toda la aplicación. No conviene mezclar violeta con botones ámbar sin una regla clara, porque se pierde la identidad visual. El color secundario (oro o ámbar) debe reservarse para indicar qué es importante en ese momento.

---

## Funcionalidades que se pueden añadir

Las propuestas están organizadas por impacto y esfuerzo estimado. Las primeras son mejoras relativamente rápidas de implementar.

### 1. Mejoras rápidas (Quick wins)

- **Botón «Copiar código» en el lobby:** permite compartir fácilmente el código de acceso a una partida.
- **Barra de PG visible en el token:** mostrar los puntos de golpe arriba o debajo del círculo del token. Es especialmente útil durante el combate.
- **Aro de color del propietario en cada token:** visualizar en el mapa quién controla cada token. El panel ya contempla el dato del dueño; faltaría representarlo visualmente.
- **Duplicar token y escena:** añadir esta opción a un menú contextual de clic derecho. Evita tener que crear manualmente varios enemigos iguales.
- **Confirmación antes de borrar:** solicitar confirmación al eliminar un token, escena o personaje para evitar pérdidas accidentales.
- **Atajos de teclado:**
  - `Espacio`: abrir o cerrar los dados.
  - `Esc`: cerrar el panel.
  - `1–5`: seleccionar un dado.
  - `Delete`: borrar el token seleccionado.
  - `+ / -`: acercar o alejar el zoom.
- **Cambiar el tamaño del token:** permitir arrastrar desde el borde para cambiar su tamaño, por ejemplo, de `1×1` a `2×2` o `3×3`. Es necesario para representar criaturas grandes, como dragones o gigantes.
- **Deseleccionar token:** hacer clic en una zona vacía del mapa para quitar la selección actual.

### 2. Combate y dados

- **Regla para medir distancias:** hacer clic y arrastrar sobre el mapa para mostrar una línea con la distancia en casillas y pies. Por defecto, una casilla equivale a 5 pies.
- **Plantillas de área:** incluir cono, esfera, cubo y línea dentro de la herramienta de medición. Las plantillas deben ser semitransparentes y permitir fijarlas durante unos segundos antes de que desaparezcan.
- **Tirada automática de iniciativa:** añadir un botón «Tirar todos» en el panel de iniciativa que utilice el modificador correspondiente de cada personaje. Resolver empates mediante el modificador de Destreza.
- **Indicadores de estado en iniciativa:** mostrar si un participante está «sorprendido» o «fuera de combate», utilizando un tono gris y un icono.
- **Condiciones y estados en tokens:** mostrar iconos debajo del nombre para condiciones como aturdido, envenenado, derribado o concentración. Se pueden manejar mediante una lista fija de condiciones de D&D.
- **Tiradas de muerte:** cuando los PG sean iguales o inferiores a 0, mostrar en el panel rápido de la ficha el registro de éxitos y fallos (3 éxitos o 3 fallos).
- **Espacios de conjuro:** incorporar en la hoja de personaje casillas marcables por nivel de conjuro.
- **Descanso corto y largo:** permitir que estas acciones restablezcan los recursos correspondientes del personaje.
- **Historial de tiradas compartido:** asegurarse de que todos los participantes puedan consultar el mismo historial. Si actualmente solo es local, convertirlo en un historial compartido para toda la mesa.

### 3. Calidad de vida del máster

- **Niebla de guerra manual (Fog of War):** incorporar herramientas de pincel para revelar u ocultar zonas del mapa. No es necesario implementar visión dinámica desde el principio; la niebla manual ya aporta mucho valor.
- **Vista previa de jugador:** añadir un botón «Ver como jugador» para comprobar qué información puede ver realmente el resto de participantes. Es especialmente útil al configurar niebla y tokens ocultos.
- **Deshacer y rehacer (Undo/Redo):** permitir revertir acciones del máster, como mover un token, borrar elementos o revelar una zona.
- **Ping en el mapa:** usar `Alt + clic` o el botón central del ratón para crear una onda expansiva visible para todos durante 3 segundos. Sirve para señalar una ubicación.
- **Menú contextual con clic derecho:** mostrar acciones para tokens y escenas directamente en el mapa, en lugar de depender exclusivamente del panel lateral.
- **Selección múltiple de tokens:** permitir seleccionar varios tokens mediante `Ctrl + clic` o un rectángulo de selección para mover grupos de criaturas al mismo tiempo.

### 4. Funciones sociales y de sesión

- **Chat de mesa:** incorporar un chat con historial, separado del registro de tiradas. También puede incluir mensajes privados o mensajes exclusivos para el máster, por ejemplo, mediante el comando `/w máster`.
- **Notificación de turno:** mostrar una notificación discreta y ofrecer un sonido opcional cuando sea el turno de un jugador.
- **Handouts y notas compartidas:** permitir crear documentos sencillos con texto enriquecido y controlar si son visibles para los jugadores.
- **Registro de sesión exportable:** permitir exportar el historial de la sesión en Markdown o JSON para facilitar la elaboración de resúmenes entre sesiones. Es una función especialmente útil para el Dungeon Master (DM).
- **Música y ambiente:** permitir configurar una URL de audio por escena para incrustar contenido externo, sin necesidad de alojar archivos de audio propios. Como alternativa, incorporar un reproductor controlado por el máster.

### 5. Ideas ambiciosas para futuras versiones

- **Visión dinámica y muros:** implementar línea de visión (line of sight) mediante raycasting. Es una de las mejoras técnicas más complejas, por lo que conviene comenzar con la niebla de guerra manual.
- **Importar fichas desde D&D Beyond:** permitir importar personajes mediante una URL pública o un archivo JSON para reducir el trabajo de preparación.
- **Diario de campaña:** crear entradas por sesión y vincularlas con personajes jugadores (PJ) y personajes no jugadores (PNJ).
- **Calendario de campaña:** registrar fechas dentro del mundo del juego para ayudar a los participantes a orientarse en la historia.
- **Soundboard:** incluir sonidos cortos para eventos como lanzar dados, desenvainar una espada, abrir una puerta o escuchar a un monstruo.

### 6. Diseño responsive y accesibilidad

Esta sección queda pendiente de desarrollar. Puede contemplar la adaptación de la interfaz a pantallas pequeñas, controles táctiles, navegación por teclado, contraste de colores y alternativas visuales o sonoras para comunicar estados importantes.
