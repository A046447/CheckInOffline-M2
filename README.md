# CheckIn Offline — versão intermédia

Protótipo Android para selecionar um evento de teste, ler um código QR pela câmara, validar um bilhete sem rede e consultar o histórico local.

## Executar

Abre no Android Studio a pasta que contém settings.gradle.kts. Usa Java 17 e o SDK Android 35. Após a sincronização do Gradle, executa o módulo app num dispositivo Android com câmara ou num emulador com câmara configurada.

## Demonstrar

1. Abre o Encontro de demonstração e escolhe Ler QR Code. Autoriza a câmara quando o Android pedir.
2. Num segundo ecrã, apresenta um QR Code de texto com o conteúdo exato abaixo. Podes usar um gerador de QR à tua escolha antes de desligar a ligação do telemóvel.

   CIO1-22222222-2222-4222-8222-222222222221

3. Em modo de avião, lê este código. A primeira leitura devolve Válido. Uma nova leitura do mesmo código devolve Já utilizado. Um QR Code com o texto bilhete-desconhecido devolve Desconhecido.
4. Fecha e reabre a aplicação. Volta a selecionar o evento e consulta o histórico para confirmar que as tentativas se mantêm.

A aplicação usa uma base SQLite local. A decisão e a gravação são efetuadas na mesma transação.
