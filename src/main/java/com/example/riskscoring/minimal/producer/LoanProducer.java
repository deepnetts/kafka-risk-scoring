package com.example.riskscoring.minimal.producer;

import com.example.riskscoring.minimal.data.LoanGenerator;
import com.example.riskscoring.minimal.domain.LabeledLoan;
import com.example.riskscoring.minimal.domain.LoanApplication;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Properties;
import java.util.Random;
import java.util.logging.Logger;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;

/**
 * Pretends to be a loan application system: sends generated applications to
 * Kafka at irregular intervals.
 */
public class LoanProducer {

    private static final Logger log = Logger.getLogger(LoanProducer.class.getName());

    static final String TOPIC = "loan-applications";

    /**
     * A different seed than the training data, so the live stream contains new
     * applications.
     */
    static final long SEED = 7;

    /**
     * Sends applications until the program is stopped.
     */
    public static void main(String[] args) throws Exception {
        Properties config = new Properties();
        config.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, "localhost:9092");
        config.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        config.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());

        ObjectMapper json = new ObjectMapper();
        LoanGenerator generator = new LoanGenerator(SEED);
        Random random = new Random(SEED);

        try (KafkaProducer<String, String> producer = new KafkaProducer<>(config)) {
            while (true) {
                LabeledLoan example = generator.next();
                LoanApplication application = example.application();   // the outcome is not sent
                String value = json.writeValueAsString(application);

                // key = application ID (decides the partition), value = the application as JSON
                producer.send(new ProducerRecord<>(TOPIC, application.applicationId(), value));
                log.info("sent " + application.applicationId()
                        + (example.defaulted() ? " <- generated as default" : ""));

                // irregular pauses, like real applications: 0.1 to 1 second
                Thread.sleep(random.nextInt(100, 1000));
            }
        }
    }
}