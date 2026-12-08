# Propuesta de diseño y evolución del VTT

## 1. Visión del proyecto

El objetivo es convertir el tablero virtual en una plataforma VTT
(*Virtual Tabletop*) para jugar juegos de rol de mesa con amigos, como
Dungeons & Dragons, Pathfinder y otros sistemas.

La aplicación debe permitir que el máster organice las partidas y
controle la aventura, mientras que los jugadores puedan gestionar sus
personajes, explorar mapas, participar en combates y comunicarse en
tiempo real.

**Dirección recomendada:** combinar la ambientación visual de *Dark
Fantasy* con la claridad y facilidad de uso de una interfaz *Modern
Fantasy*.

------------------------------------------------------------------------

## 2. Identidad visual

### 2.1 Estilos considerados

  -----------------------------------------------------------------------
  Estilo                  Características         Enfoque
  ----------------------- ----------------------- -----------------------
  Dark Fantasy            Fondos oscuros, dorado  Ambientación de
                          envejecido, pergamino y fantasía medieval
                          ornamentos medievales   

  Arcane Fantasy          Morados, azules, runas  Magia y elementos
                          y efectos luminosos     arcanos

  Modern Fantasy          Interfaz minimalista,   Usabilidad y apariencia
                          grafito, acentos verdes profesional
                          y dorados               

  Híbrido recomendado     Ambientación Dark       Equilibrio entre
                          Fantasy con componentes inmersión y facilidad
                          Modern Fantasy          de uso
  -----------------------------------------------------------------------

### 2.2 Paleta de colores principal: Dark Fantasy

  Nombre             HEX         Uso
  ------------------ ----------- --------------------------------------------
  Obsidiana          `#171717`   Fondo principal
  Carbón medieval    `#24211E`   Sidebar y paneles
  Madera oscura      `#342C26`   Superficies y tarjetas
  Oro antiguo        `#C6A15B`   Acciones principales, selección y detalles
  Pergamino          `#E8DCC4`   Texto destacado
  Rojo sangre        `#8C3838`   Peligro, combate y acciones destructivas
  Verde bosque       `#426B55`   Vida, éxito y estados positivos
  Azul acero         `#527B9B`   Información y elementos auxiliares
  Violeta arcano     `#8062A6`   Magia y conjuros
  Texto secundario   `#A69B8B`   Descripciones y metadatos
  Bordes             `#494039`   Separadores y contornos

**Criterio de uso:** el dorado debe reservarse para elementos
importantes, estados seleccionados y acciones principales. No conviene
utilizarlo en todos los componentes.

### 2.3 Tipografías

-   **Cinzel:** títulos de campañas, encabezados, nombres de escenas y
    personajes.
-   **Inter:** botones, formularios, estadísticas, inventario, mensajes
    y navegación.

Se recomienda utilizar las tipografías decorativas únicamente en títulos
para mantener la legibilidad de la interfaz.

------------------------------------------------------------------------

## 3. Diseño de las pantallas

### 3.1 Lobby: salón de aventuras

La lista de partidas debe sentirse como una colección de campañas, no
como un panel administrativo.

Cada tarjeta de campaña puede mostrar:

-   Imagen de portada.
-   Nombre de la aventura.
-   Nombre del máster.
-   Número de jugadores.
-   Última sesión.
-   Personaje utilizado por el jugador.
-   Estado de la campaña: en curso, pausada o finalizada.
-   Acción para continuar la partida.

Otras funciones del lobby:

-   Crear campaña.
-   Unirse mediante código.
-   Copiar código de invitación.
-   Consultar invitaciones pendientes.
-   Consultar campañas recientes.

### 3.2 Mesa de juego

La mesa es el área principal de la aplicación. Debe priorizar el espacio
disponible para el mapa y evitar que los paneles laterales lo reduzcan
demasiado.

Distribución sugerida:

1.  **Barra superior:** campaña, escena activa y controles generales.
2.  **Barra lateral de herramientas:** selección, movimiento, capas,
    dibujo y medición.
3.  **Área central:** mapa, rejilla y tokens.
4.  **Panel lateral:** jugadores, personajes y estado de la partida.
5.  **Barra inferior:** chat, dados, iniciativa y herramientas rápidas.

Herramientas recomendadas:

-   Seleccionar y mover tokens.
-   Medir distancias.
-   Dibujar sobre el mapa.
-   Colocar marcadores.
-   Activar o desactivar la niebla de guerra.
-   Mostrar u ocultar zonas.
-   Controlar iluminación.
-   Guardar posiciones.

El máster debe disponer de herramientas adicionales para administrar la
escena, los tokens y la información que los jugadores pueden ver.

### 3.3 Personajes: hojas de aventura

Se recomienda dividir la ficha en pestañas para evitar formularios
demasiado largos.

  -----------------------------------------------------------------------
  Pestaña                             Contenido
  ----------------------------------- -----------------------------------
  General                             Nombre, raza, clase, nivel y
                                      trasfondo

  Atributos                           Fuerza, destreza, constitución,
                                      inteligencia, sabiduría y carisma

  Combate                             Puntos de golpe, clase de armadura,
                                      iniciativa y velocidad

  Habilidades                         Salvaciones, competencias y
                                      habilidades

  Conjuros                            Lista de conjuros, espacios y
                                      niveles

  Inventario                          Armas, armaduras y objetos

  Historia                            Biografía, notas y relaciones
  -----------------------------------------------------------------------

Elementos visuales adicionales:

-   Retrato del personaje.
-   Ilustración o fondo temático.
-   Insignia de clase.
-   Indicadores de nivel y experiencia.
-   Barras de puntos de golpe y recursos.

### 3.4 Combate

El panel de combate debe permitir identificar rápidamente quién tiene el
turno y cuál es el estado de cada combatiente.

Funciones sugeridas:

-   Personaje cuyo turno está activo.
-   Indicador de ronda.
-   Barra de iniciativa.
-   Puntos de golpe de cada combatiente.
-   Condiciones y estados alterados.
-   Temporizador opcional de turno.
-   Registro de acciones.

El personaje activo puede resaltarse con un borde o iluminación dorada.

------------------------------------------------------------------------

## 4. Funcionalidades adicionales

### 4.1 Prioridad alta: experiencia de juego

#### Niebla de guerra (*Fog of War*)

-   El máster oculta partes del mapa.
-   Los jugadores solamente ven las zonas descubiertas.
-   El máster puede revelar áreas manualmente mediante un pincel.
-   La información oculta debe permanecer invisible para los jugadores.

#### Tokens personalizados

-   Cargar imágenes y retratos.
-   Elegir marcos y tamaños.
-   Mostrar barras de vida.
-   Mostrar indicadores de estado.
-   Vincular tokens con fichas de personajes.
-   Configurar visibilidad y permisos.

#### Herramienta de medición

-   Medir distancias entre tokens.
-   Mostrar pies o metros.
-   Configurar escala de la rejilla.
-   Calcular movimiento según las reglas de la partida.
-   Mostrar el resultado visualmente sobre el mapa.

#### Herramientas de dibujo

-   Dibujar líneas, flechas y círculos.
-   Marcar zonas de peligro.
-   Señalar rutas y ubicaciones.
-   Compartir dibujos en tiempo real.
-   Permitir al máster borrar o limpiar las anotaciones.

#### Chat de partida

-   Chat general.
-   Mensajes privados.
-   Mensajes exclusivos del máster.
-   Envío de resultados de dados.
-   Historial de mensajes.
-   Notificaciones de nuevos mensajes.

### 4.2 Prioridad media: profundidad de la plataforma

#### Biblioteca de recursos

Un espacio para que el máster organice:

-   Mapas.
-   Tokens.
-   Retratos.
-   Ilustraciones.
-   Objetos.
-   Monstruos.
-   Música y sonidos.

#### Sistema de condiciones

Permitir asignar estados a personajes y criaturas, por ejemplo:

-   Envenenado.
-   Aturdido.
-   Paralizado.
-   Cegado.
-   Asustado.
-   Inconsciente.
-   Concentración.

Cada condición puede tener una descripción, duración y un indicador
visual.

#### Registro de aventura

Una bitácora para conservar:

-   Eventos importantes.
-   Combates.
-   Personajes encontrados.
-   Objetos obtenidos.
-   Decisiones del grupo.
-   Resumen de cada sesión.

#### Notas privadas

El máster puede guardar información que solamente él pueda consultar:

-   Secretos.
-   Trampas.
-   Encuentros futuros.
-   Información de personajes no jugadores.
-   Eventos preparados para la aventura.

#### Música ambiental

Permitir que el máster reproduzca música o sonidos para los jugadores.

Categorías sugeridas:

-   Exploración.
-   Combate.
-   Mazmorras.
-   Aldeas.
-   Jefes finales.

### 4.3 Prioridad avanzada: características diferenciadoras

  Funcionalidad           Descripción
  ----------------------- ---------------------------------------------
  Iluminación dinámica    Antorchas, visión nocturna y fuentes de luz
  Dados 3D                Dados animados con efectos visuales
  Compendio               Reglas, objetos, criaturas y hechizos
  Constructor de mapas    Crear mapas desde la plataforma
  Macros                  Guardar tiradas y acciones frecuentes
  Plantillas de combate   Áreas de efecto y alcance de habilidades
  Calendario de campaña   Registrar sesiones y acontecimientos
  Sistema de permisos     Control detallado de acciones por jugador

------------------------------------------------------------------------

## 5. Mejoras pequeñas de experiencia de usuario

Estas mejoras son relativamente sencillas y pueden hacer que la
plataforma sea más cómoda:

-   Botón para copiar códigos de invitación.
-   Atajos de teclado.
-   Modo de pantalla completa.
-   Controles de zoom además de los gestos táctiles.
-   Notificaciones cuando un jugador entra o sale.
-   Indicador de quién está hablando o escribiendo.
-   Confirmación antes de eliminar personajes o escenas.
-   Guardado automático.
-   Recuperación de la partida después de una desconexión.
-   Personalización del tema de cada campaña.

También es importante probar la interfaz en distintos tamaños de
pantalla y navegadores, especialmente las interacciones táctiles de la
mesa.

------------------------------------------------------------------------

## 6. Estructura de navegación propuesta

### Menú principal

**Principal** - Inicio / Lobby. - Mis campañas. - Mis personajes.

**Recursos** - Compendio. - Biblioteca. - Dados y macros.

**Configuración** - Ajustes. - Perfil.

### Navegación dentro de una partida

La mesa debe tener una navegación diferente al resto de la aplicación.
Se recomienda minimizar el menú lateral y dar prioridad al mapa.

Herramientas principales: - Mapa. - Tokens. - Capas. - Dibujo. -
Medición. - Dados. - Iniciativa. - Chat. - Jugadores.

------------------------------------------------------------------------

## 7. Tecnologías y recursos de diseño

Estas tecnologías pueden evaluarse según la arquitectura actual del
proyecto. No es necesario incorporarlas todas.

  -----------------------------------------------------------------------
  Tecnología                          Posible uso
  ----------------------------------- -----------------------------------
  Lucide Icons                        Iconografía consistente

  Google Fonts                        Tipografías Cinzel e Inter

  Tailwind CSS                        Sistema de estilos y colores

  Socket.IO o WebSockets              Sincronización en tiempo real, si
                                      la arquitectura lo requiere

  Howler.js                           Música y efectos ambientales

  Konva.js o Fabric.js                Dibujo y manipulación de elementos
                                      sobre el mapa

  PixiJS                              Renderizado 2D avanzado para mapas
                                      y tokens
  -----------------------------------------------------------------------

**Recomendación técnica:** antes de agregar dependencias, revisar cómo
está implementado actualmente el tablero. Se debe evitar duplicar
funcionalidades existentes o introducir librerías que no sean
necesarias.

------------------------------------------------------------------------

## 8. Roadmap de desarrollo

Se recomienda implementar las mejoras de forma progresiva.

  Etapa   Objetivo                               Prioridad
  ------- -------------------------------------- -----------
  1       Rediseño visual completo               Alta
  2       Chat y notificaciones                  Alta
  3       Tokens personalizados                  Alta
  4       Niebla de guerra                       Alta
  5       Medición y dibujo                      Alta
  6       Condiciones y estados                  Media
  7       Biblioteca de recursos                 Media
  8       Música ambiental                       Media
  9       Iluminación dinámica                   Avanzada
  10      Compendio y automatización de reglas   Avanzada

### Criterios para avanzar entre etapas

-   Las funcionalidades existentes deben seguir funcionando.
-   Las acciones importantes deben sincronizarse correctamente entre los
    jugadores.
-   Los permisos del máster y de los jugadores deben respetarse.
-   Los cambios importantes deben guardarse y recuperarse después de una
    reconexión.
-   La interfaz debe probarse en escritorio y dispositivos móviles.
-   Las nuevas dependencias deben justificarse por una necesidad
    concreta.

------------------------------------------------------------------------

## 9. Principios de diseño del proyecto

1.  **Inmersión:** la interfaz debe transmitir una ambientación de
    fantasía sin dificultar el juego.
2.  **Legibilidad:** estadísticas, fichas y mensajes deben ser fáciles
    de leer.
3.  **Usabilidad:** las acciones frecuentes deben estar a pocos clics.
4.  **Espacio para el mapa:** la mesa debe aprovechar la mayor parte de
    la pantalla.
5.  **Consistencia:** los colores, iconos, botones y paneles deben
    seguir un mismo sistema visual.
6.  **Sincronización:** los cambios importantes deben reflejarse
    correctamente para todos los participantes.
7.  **Permisos:** cada jugador debe poder acceder únicamente a las
    acciones e información que le corresponden.
8.  **Adaptabilidad:** la aplicación debe funcionar en escritorio,
    tabletas y móviles.

------------------------------------------------------------------------

## 10. Visión final

La meta es que el proyecto evolucione de un tablero para mover fichas a
un entorno completo para jugar rol de mesa.

El máster debe tener herramientas para preparar y dirigir aventuras,
controlar mapas, administrar encuentros y compartir información. Los
jugadores deben contar con sus personajes, dados, inventario, chat y
herramientas necesarias para participar.

La identidad visual recomendada es **Dark Fantasy + Modern Fantasy**: un
mundo medieval oscuro y atractivo, presentado mediante una interfaz
clara, moderna y funcional.
