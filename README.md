# ProjetoPCD_26_27_IscoT

Simulação de uma casa inteligente, feita para a UC de Programação Concorrente e Distribuída. Os sensores enviam leituras a um servidor central, que as encaminha para os decisores. Os decisores respondem com ordens, que o servidor encaminha para os atuadores da mesma área.

```
sensor → servidor → decisor → servidor → atuador
```

## Compilar

É necessário Java 16 ou superior. Na pasta do projeto:

**Windows (PowerShell)**
```powershell
javac -encoding UTF-8 -d bin (Get-ChildItem src -Recurse -Filter *.java).FullName
```

**macOS, Linux ou Git Bash**
```bash
javac -encoding UTF-8 -d bin $(find src -name '*.java')
```

## Executar

Cada programa corre no seu próprio terminal. O servidor tem de ser o primeiro; o porto é opcional (por omissão, 12345):

```
java -cp bin iscot.server.IscoTServer 12345
```

Todos os clientes recebem os mesmos argumentos, `IP PORTO AREA TIPO`. Exemplo com a iluminação da cozinha:

```
java -cp bin iscot.client.actuators.LightActuator localhost 12345 Kitchen ACTUATOR
java -cp bin iscot.client.deciders.LightingDecider localhost 12345 Kitchen DECIDER
java -cp bin iscot.client.LightSensor localhost 12345 Kitchen SENSOR
```

Ao mover o slider do sensor para menos de 30%, a lâmpada acende. A partir de 50%, apaga.

- **Áreas:** `Kitchen`, `WC`, `LivingRoom`, `BedRoom`, `Garden`
- **Tipos:** `SENSOR`, `DECIDER`, `ACTUATOR`

No VS Code, todos os programas estão também disponíveis em *Run and Debug*, já com os argumentos preenchidos.

## Programas e regras

| Sensor (`iscot.client`) | Decisor (`iscot.client.deciders`) | Atuador (`iscot.client.actuators`) | Regra |
|---|---|---|---|
| `LightSensor` | `LightingDecider` | `LightActuator` | Acende abaixo de 30%, apaga a partir de 50% |
| `TemperatureSensor` | `TemperatureDecider` | `ACActuator` | Arrefece acima de 26 °C até chegar a 24 °C; aquece abaixo de 18 °C até chegar a 21 °C |
| `HumiditySensor` | `VentilationDecider` | `Ventilator` e `ACActuator` | Ventila acima de 70%, desliga com 60% ou menos; o AC só ventila se não estiver a aquecer ou a arrefecer |
| `GroundMoistureSensor` | `IrrigationDecider` | `IrrigationActuator` | Rega durante 10 minutos abaixo de 30%, desliga a partir de 60% |
