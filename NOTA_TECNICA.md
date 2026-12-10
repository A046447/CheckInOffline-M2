# CheckIn Offline

**Mini-projeto individual M2 · Computação Móvel**

## 1. Problema e objetivo

A validação de bilhetes à entrada de um evento pode parar se depender de ligação permanente ao servidor. O projeto compara dois modos de operação na mesma aplicação Android. O modo principal permite consultar o catálogo local e continuar a admitir participantes durante uma falha de Internet. Ao recuperar a ligação, o dispositivo envia as operações registadas para o servidor.

## 2. Arquitetura e implementação

A interface em Kotlin e Jetpack Compose apresenta o estado através de ViewModels, StateFlow e Navigation Compose. O repositório combina dados locais de Room e uma API REST chamada com Retrofit e OkHttp. A base Room guarda eventos, bilhetes, tentativas e operações online por confirmar. A câmara é controlada por CameraX. O modelo de leitura do ML Kit viaja com a aplicação. O código gerado com ZXing contém apenas um token aleatório e um prefixo de formato. O servidor FastAPI guarda o catálogo e as operações em SQLite.

Cada leitura local consulta o bilhete do evento ativo. Numa transação Room, a aplicação marca como utilizado um bilhete disponível e grava o registo pendente. Também guarda recusas por código desconhecido ou bilhete usado. A fila é enviada por WorkManager, com rede disponível e novas tentativas após falhas transitórias. Uma leitura online envia o código ao servidor, que decide numa transação. O UUID de uma operação online é guardado antes do pedido. Se a resposta se perder, a leitura repetida reutiliza o UUID e recupera a decisão anterior.

O servidor aceita um reenvio com a mesma operação e conteúdo devolvendo a resposta anterior. Guarda um conflito se receber uma admissão offline cuja entrada já tenha sido confirmada para o mesmo bilhete. A operação em conflito permanece no histórico. Uma restrição em SQLite garante uma admissão confirmada por bilhete, mesmo quando chegam pedidos simultâneos.

## 3. Comparação das abordagens

| Critério | Validação online | Validação offline-first |
| --- | --- | --- |
| Tempo de resposta | Inclui preparação de dados, ida e volta ao servidor e armazenamento do resultado | Consulta e transação no próprio dispositivo |
| Falha da ligação | A decisão fica por confirmar até voltar a tentar online | Os bilhetes já guardados podem ser validados |
| Persistência | Servidor e réplica da decisão no dispositivo | Registo local imediato, envio posterior |
| Duplicados | A base do servidor centraliza a confirmação | Impede o duplicado no dispositivo. Entre dispositivos desligados, a deteção ocorre na sincronização |
| Recuperação | O mesmo UUID recupera a resposta se a ligação cair depois da gravação no servidor | WorkManager recupera a fila, incluindo operações interrompidas durante o envio |

A aplicação guarda tempos de operação do próprio dispositivo. As estatísticas mostram a mediana e o número de observações de cada modo. Para uma comparação experimental repetem-se os dois modos com lotes equivalentes de bilhetes e as mesmas condições. Na demonstração usa-se um único dispositivo de validação.

## 4. Evidências e testes

**Compilação Android.** O Gradle gerou o APK de depuração e o APK de testes instrumentados. A assinatura do APK de depuração foi verificada. Os sete testes na JVM passaram. Três cobrem as regras e os tokens. Quatro usam Robolectric para verificar a admissão única em leituras simultâneas, a reabertura da base Room, a recuperação da fila e o reenvio de uma decisão online.

**API e base de dados.** Os oito testes FastAPI passaram. Os cenários incluem catálogo, recusas, concorrência, persistência, repetição e conflitos. Um pedido HTTP ao servidor Uvicorn em execução também devolveu uma admissão e permitiu consultar a confirmação pelo UUID.

**A validar no dispositivo.** A leitura com a câmara, a execução dos testes instrumentados e o agendamento do WorkManager após perda e recuperação da rede devem ser verificados no emulador ou no telemóvel. As medições de latência da demonstração também ficam dependentes desse ambiente.

O README inclui um guião de sete cenários com os resultados esperados e os pedidos para conferir as operações no servidor.

**Utilização de IA.** Durante a implementação, a IA propôs usar um UUID persistente para cada decisão e separar conflitos de reenvios. A proposta foi aceite e verificada executando testes FastAPI que repetem o mesmo pedido, reenviam um pedido com o conteúdo alterado e apresentam uma segunda admissão do mesmo bilhete com outro UUID. Os resultados confirmados foram, respetivamente, a mesma resposta, HTTP 409 e o estado de conflito.

## 5. Limitações

O modo local exige bilhetes disponíveis no dispositivo antes de perder a ligação. Dois dispositivos offline podem aceitar o mesmo bilhete antes da primeira sincronização. O servidor indica esse conflito depois de receber as operações. Novas tentativas e reabertura da aplicação não pressupõem entrega imediata, porque o WorkManager depende do estado e agendamento do Android. O servidor é para demonstração local com dados fictícios. Uma instalação numa organização exigiria autenticação de operadores, gestão do catálogo central, transporte cifrado e controlo do acesso aos dados.

Referências técnicas — [Arquitetura offline-first no Android](https://developer.android.com/topic/architecture/data-layer/offline-first), [ML Kit Barcode Scanning](https://developers.google.com/ml-kit/vision/barcode-scanning/android), [WorkManager](https://developer.android.com/topic/libraries/architecture/workmanager), [FastAPI](https://fastapi.tiangolo.com/) e [Códigos QR com ZXing](https://github.com/zxing/zxing).
