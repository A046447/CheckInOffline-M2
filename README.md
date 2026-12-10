# CheckIn Offline

Protótipo Android do mini-projeto M2. A aplicação permite gerir eventos e bilhetes fictícios, validar códigos QR, consultar o histórico e sincronizar registos com um servidor de demonstração.

## Executar no Android Studio

Clona o repositório e abre a pasta que contém settings.gradle.kts. Instala o SDK Android 35. Seleciona o JDK 17 ou 21 como JVM do Gradle. Se o Android Studio propuser a JVM 25 incompatível com o Gradle 8.11.1, escolhe Use JVM 21. Depois da sincronização do Gradle, executa o módulo app num emulador ou dispositivo Android.

## Demonstrar a validação local

1. Escolhe Abrir painel e seleciona o Encontro de demonstração, que inclui bilhetes fictícios.
2. Em Consultar bilhetes, abre um bilhete e guarda o QR Code. Em Validar bilhete, podes apontar a câmara para um segundo ecrã, importar a imagem guardada ou introduzir o código do bilhete.
3. Em modo local e sem ligação, valida um bilhete disponível. A primeira leitura regista uma admissão. A segunda identifica o bilhete como já utilizado. Um código de outro evento é desconhecido.
4. Fecha e reabre a aplicação e consulta o histórico do evento para verificar se os registos persistem.

## Servidor de demonstração

Com Python 3.10 ou superior, instala as dependências de server/requirements.txt e executa, na raiz do projeto:

```text
python -m uvicorn server.main:app_factory --factory --host 127.0.0.1 --port 8000
```

Na variante debug, o emulador do Android Studio pode aceder ao servidor em http://10.0.2.2:8000/. Nas definições da aplicação, seleciona o modo Online para validar através do servidor ou mantém o modo Local e usa o ecrã de sincronização para enviar registos pendentes.

Consulta a [nota técnica](NOTA_TECNICA.md) para mais pormenores sobre a implementação.
