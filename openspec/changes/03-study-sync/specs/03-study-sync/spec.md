## ADDED Requirements

### Requirement: T04 Mascota autónoma, temporizador, gestos y sonidos
El sistema SHALL cumplir el siguiente criterio: Sesión continúa sin red; audio no genera bucle acústico; gestos y confirmaciones producen un solo efecto; montaje y consumo documentados.

#### Scenario: Verificación de T04
- **GIVEN** las dependencias completadas y el entorno registrado
- **WHEN** se ejecuta la verificación de T04
- **THEN** Sesión continúa sin red; audio no genera bucle acústico; gestos y confirmaciones producen un solo efecto; montaje y consumo documentados.

#### Scenario: Evidencia insuficiente de T04
- **WHEN** falta evidencia o falla un criterio de aceptación
- **THEN** el issue permanece pendiente y se registra la limitación sin afirmar éxito

### Requirement: T05 Historial, acceso local y sincronización incremental
El sistema SHALL cumplir el siguiente criterio: Room persiste en ambas plataformas; páginas repetidas no duplican; borrados no reaparecen; al menos 300 muestras tras corte de cinco minutos.

#### Scenario: Verificación de T05
- **GIVEN** las dependencias completadas y el entorno registrado
- **WHEN** se ejecuta la verificación de T05
- **THEN** Room persiste en ambas plataformas; páginas repetidas no duplican; borrados no reaparecen; al menos 300 muestras tras corte de cinco minutos.

#### Scenario: Evidencia insuficiente de T05
- **WHEN** falta evidencia o falla un criterio de aceptación
- **THEN** el issue permanece pendiente y se registra la limitación sin afirmar éxito

### Requirement: T05 Lectura incremental de eventos de la placa
La placa SHALL servir a los clientes emparejados páginas ordenadas de hasta 32 eventos en `GET /v1/events`. La app SHALL guardar los eventos y su cursor por arranque en una sola transacción.

#### Scenario: Más de 32 eventos disponibles
- **GIVEN** 33 eventos consecutivos disponibles después del cursor
- **WHEN** la app pide una página y después consulta con el cursor recibido
- **THEN** obtiene primero los 32 más antiguos y después el evento restante

#### Scenario: Página repetida o fallo antes de confirmar
- **GIVEN** una página que sigue disponible y un cursor de lectura guardado
- **WHEN** la app falla antes de confirmar la transacción o vuelve a aplicar la página
- **THEN** la app recupera los mismos eventos sin duplicados ni saltos y conserva el cursor más avanzado que haya confirmado

#### Scenario: Cursor anterior a la primera entrada conservada
- **GIVEN** un cursor del arranque actual y entradas posteriores a él que ya se perdieron
- **WHEN** el cliente pide la página siguiente
- **THEN** recibe `gap: true` y los primeros eventos aún disponibles, y la app guarda y muestra la brecha

#### Scenario: Reinicio de la placa con un cursor guardado
- **GIVEN** que la placa emitió un nuevo identificador de arranque
- **WHEN** la app usa un cursor del arranque anterior
- **THEN** la placa rechaza el cursor y la app registra la discontinuidad y empieza desde cero para el nuevo arranque, conservando el historial anterior

### Requirement: T05 Réplica local Android a Windows según D13
Android SHALL enviar lotes pendientes durables a la app de Windows emparejada, con identidad verificada en ambos extremos. Windows SHALL confirmar el cursor del lote solo después de guardar los cambios en Room.

#### Scenario: Corte de red o confirmación perdida
- **GIVEN** un lote pendiente en Android
- **WHEN** la red cae antes del envío o Windows lo guarda pero se pierde su confirmación
- **THEN** Android conserva el lote y lo reintenta al recuperar el enlace autenticado
- **AND** Windows confirma el cursor durable del lote sin aplicar ningún registro dos veces

#### Scenario: Confirmación fuera del lote pendiente
- **GIVEN** un lote enviado y pendiente de confirmación
- **WHEN** Android recibe una confirmación con otro flujo, otro lote o un cursor distinto del final esperado
- **THEN** conserva el lote pendiente y su cursor anterior

#### Scenario: Marca de borrado seguida por una copia antigua
- **GIVEN** que Windows guardó la marca de borrado de una nota
- **WHEN** vuelve a recibir la nota con una revisión anterior
- **THEN** la nota sigue borrada y la marca permanece guardada

#### Scenario: Borrador de un acompañante sin red
- **WHEN** el acompañante desconectado edita una nota o un recordatorio
- **THEN** el cambio queda como borrador local y se excluye de los lotes hasta que el centro lo valide como operación nueva

#### Scenario: Identidad ausente, revocada o distinta de la fijada
- **WHEN** Android o Windows no puede verificar la identidad emparejada del otro extremo
- **THEN** se bloquea la sincronización, Windows no aplica cambios y Android conserva el lote pendiente

### Requirement: V02 Implementar interfaz compartida y estados de error
El sistema SHALL cumplir el siguiente criterio: Implementar componentes Compose sobre contratos reales de T04/T05/T07, entregándolos por función; mostrar loading, error, sin IA y confirmación sin simular éxito.

#### Scenario: Verificación de V02
- **GIVEN** las dependencias completadas y el entorno registrado
- **WHEN** se ejecuta la verificación de V02
- **THEN** Implementar componentes Compose sobre contratos reales de T04/T05/T07, entregándolos por función; mostrar loading, error, sin IA y confirmación sin simular éxito.

#### Scenario: Evidencia insuficiente de V02
- **WHEN** falta evidencia o falla un criterio de aceptación
- **THEN** el issue permanece pendiente y se registra la limitación sin afirmar éxito

### Requirement: T06 Descubrimiento y relevo Android/Windows
El sistema SHALL cumplir el siguiente criterio: Windows toma control autorizado y Android lo recupera tras suspensión/corte; nunca dos centros; salida abrupta marca contabilidad incierta.

#### Scenario: Verificación de T06
- **GIVEN** las dependencias completadas y el entorno registrado
- **WHEN** se ejecuta la verificación de T06
- **THEN** Windows toma control autorizado y Android lo recupera tras suspensión/corte; nunca dos centros; salida abrupta marca contabilidad incierta.

#### Scenario: Evidencia insuficiente de T06
- **WHEN** falta evidencia o falla un criterio de aceptación
- **THEN** el issue permanece pendiente y se registra la limitación sin afirmar éxito

