package com.dropwear.devbroker;

import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import org.apache.qpid.server.SystemLauncher;

/**
 * Broker AMQP 0-9-1 en mémoire sur localhost:5672 (utilisateurs dropflow / dropflow et guest / guest), pour lancer les services
 * qui utilisent RabbitMQ sans Docker. Les messages sont perdus à l'arrêt : ne jamais l'utiliser en production.
 * Différences avec RabbitMQ : pas de console web (voir peek-queue.sh), arguments x-dead-letter-* acceptés mais ignorés.
 *
 *   java -jar target/dev-broker-0.1.0-SNAPSHOT.jar          (port 5672)
 *   java -Damqp.port=5673 -jar target/dev-broker-...jar     (autre port)
 */
public final class DevBroker {

    private DevBroker() {
    }

    public static void main(String[] args) throws Exception {
        // Qpid lit ses ressources par des URL classpath: et data: ; dans un jar exécutable Spring Boot,
        // le JDK ne trouve pas ces handlers tout seul : on les déclare ici.
        URL.setURLStreamHandlerFactory(protocol -> switch (protocol) {
            case "classpath" -> new org.apache.qpid.server.util.urlstreamhandler.classpath.Handler();
            case "data" -> new org.apache.qpid.server.util.urlstreamhandler.data.Handler();
            default -> null;
        });

        String port = System.getProperty("amqp.port", "5672");
        Path workDir = Files.createTempDirectory("dropwear-dev-broker");

        Map<String, Object> context = new HashMap<>();
        context.put("qpid.amqp_port", port);
        context.put("qpid.work_dir", workDir.toString());
        // Les files DropFlow (M1, M2, M3) portent x-dead-letter-exchange / x-dead-letter-routing-key, propres à RabbitMQ.
        // Qpid les refuse par défaut : on les accepte (avec un avertissement) mais il ne les applique pas. Les services
        // republient eux-mêmes vers la DLQ après leurs essais, donc le comportement reste correct sur ce broker.
        context.put("queue.behaviourOnUnknownDeclareArgument", "LOG");

        Map<String, Object> attributes = new HashMap<>();
        attributes.put("type", "Memory");
        attributes.put("initialConfigurationLocation", DevBroker.class.getResource("/dev-broker-config.json").toExternalForm());
        attributes.put("startupLoggedToSystemOut", true);
        attributes.put("context", context);

        SystemLauncher launcher = new SystemLauncher();
        Runtime.getRuntime().addShutdownHook(new Thread(launcher::shutdown));
        launcher.startup(attributes);
        System.out.println("Broker AMQP de développement prêt sur localhost:" + port + " (dropflow / dropflow, guest / guest)");
    }
}
