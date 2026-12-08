# Tablero virtual de rol: estilo e ideas

## Estilo: "taberna a la luz de las velas"

Fondos oscuros cálidos (no negro puro, que cansa en sesiones largas), texto color pergamino, oro como color principal y acentos que ya significan algo en D&D.

### Paleta

```css
:root {
  --bg: #14110F;          /* fondo */
  --panel: #1F1A17;       /* paneles */
  --panel-2: #2A231E;     /* paneles elevados */
  --border: #3D332B;      /* bordes */
  --text: #EDE4D3;        /* texto */
  --text-muted: #A89B87;  /* texto secundario */

  --gold: #D4A24C;        /* botones principales, turno activo, crítico */
  --arcane: #8B6FE0;      /* todo lo del máster: tiradas ocultas, tokens ocultos */
  --blood: #C2412D;       /* daño, borrar, PG bajos, pifia */
  --heal: #4F9D69;        /* curación, PG altos, conectado */
  --info: #3E8FB0;        /* tiradas privadas, enlaces */
  --warn: #E0873A;        /* estados, reconectando */
}
```

### Colores de tokens

`#E05A47` `#E8A33D` `#7DBF5A` `#3FB8A8` `#4F86E0` `#A06FE0` `#E06FB0` `#C9C1B0`

### Pautas de estilo

- **Tipografía:** Cinzel o Spectral para títulos, Inter para la interfaz y JetBrains Mono para los números de los dados (así los resultados no "bailan").
- **Regla de oro:** el oro solo marca lo importante (acción principal, turno actual, crítico). Si todo brilla, nada destaca.
- **El morado es del máster:** todo lo que solo ve el máster (tokens ocultos, tiradas secretas) lleva borde o fondo morado.
- **Tokens:** además del color, iniciales o imagen (ayuda con daltonismo y colores parecidos). Borde dorado para el token del turno activo.
- **Detalles con encanto:** un 20 natural con animación dorada, un 1 con un temblor rojo y una barra de PG que pasa de verde a naranja a rojo.

---

## Ideas para añadir

### Arreglos rápidos (poco esfuerzo, mucho impacto)

- [ ] Botón para copiar el código de invitación, o un enlace directo para unirse.
- [ ] Ocultar "Simular caída" y las latencias detrás de un modo desarrollador.
- [ ] Barra de PG pequeña sobre cada token.
- [ ] Condiciones como íconos en los tokens (envenenado, derribado, concentración…).
- [ ] Ventaja y desventaja en las tiradas con un clic.
- [ ] Al añadir a la iniciativa, tirarla automáticamente con el modificador de la ficha.

### Mapa

- [ ] **Niebla de guerra:** el máster revela zonas a mano.
- [ ] Regla para medir distancias en pies o casillas.
- [ ] Plantillas de área: cono, círculo, línea y cubo.
- [ ] Ping: un clic largo hace una onda visible para todos.
- [ ] Dibujo libre para marcar trampas o planes.
- [ ] Imágenes en los tokens y tamaños (Grande = 2x2, Enorme = 3x3).
- [ ] Capas: mapa, tokens y capa del máster solo visible para él.

### Fichas y combate

- [ ] Ataques desde la ficha: un botón que tira el ataque y, si acierta, el daño.
- [ ] Espacios de conjuro con casillas para marcar los gastados.
- [ ] Descanso corto y largo que recupere PG y espacios automáticamente.
- [ ] Aplicar daño desde el resultado del dado a un token.

### Social y ambiente

- [ ] Chat con comandos como `/r 2d6+3` y susurros privados.
- [ ] Handouts: el máster enseña una imagen o carta a uno o a todos los jugadores.
- [ ] Música y sonido ambiental sincronizado (taberna, lluvia, combate).
- [ ] Diario de campaña con notas compartidas y resumen de sesiones.

### Más adelante

- [ ] Visión e iluminación dinámica (los jugadores solo ven lo que su token ve).
- [ ] Compendio del SRD para buscar conjuros y monstruos.
- [ ] Exportar e importar fichas en JSON.

---

## Por dónde empezar

1. Copiar invitación
2. Barras de PG en los tokens
3. Niebla de guerra
4. Regla de medición

Con esas cuatro, la mesa ya se siente completa en una sesión real.
