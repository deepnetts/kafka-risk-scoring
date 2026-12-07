package com.example.riskscoring.minimal.scoring;

import com.example.riskscoring.minimal.domain.LoanApplication;
import com.example.riskscoring.minimal.domain.RiskScore;
import com.example.riskscoring.minimal.model.RiskModel;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import deepnetts.core.DeepNetts;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.logging.Logger;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;

/**
 * Reads loan applications from the "loan-applications" topic, scores each one
 * with the trained model and sends the result to the "risk-scores" topic.
 */
public class RiskScoringService {

    private static final Logger log = Logger.getLogger(RiskScoringService.class.getName());

    static final String INPUT_TOPIC = "loan-applications";
    static final String OUTPUT_TOPIC = "risk-scores";

    /**
     * Kafka remembers for each group how far it has read, so a restarted
     * service continues where it stopped.
     */
    static final String GROUP_ID = "risk-scoring-service";

    /**
     * Scores applications until the program is stopped.
     */
    public static void main(String[] args) throws Exception {
        DeepNetts.getInstance().setMaxThreads(1);

        Properties consumerConfig = new Properties();
        consumerConfig.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, "localhost:9092");
        consumerConfig.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        consumerConfig.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        consumerConfig.put(ConsumerConfig.GROUP_ID_CONFIG, GROUP_ID);
        // on the very first start, when the group has no position yet, read the topic from the beginning
        consumerConfig.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");

        Properties producerConfig = new Properties();
        producerConfig.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, "localhost:9092");
        producerConfig.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        producerConfig.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());

        ObjectMapper json = new ObjectMapper();
        RiskModel model = new RiskModel(RiskModel.MODEL_FILE);
        log.info("loaded the risk model from " + RiskModel.MODEL_FILE);

        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(consumerConfig);
                KafkaProducer<String, String> producer = new KafkaProducer<>(producerConfig)) {
            consumer.subscribe(List.of(INPUT_TOPIC));
            log.info("risk scoring service started, waiting for loan applications");

            while (true) {
                ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(1000));
                for (ConsumerRecord<String, String> record : records) {
                    String position = "partition " + record.partition() + ", offset " + record.offset();

                    LoanApplication application;
                    try {
                        application = json.readValue(record.value(), LoanApplication.class);
                    } catch (JsonProcessingException | IllegalArgumentException e) {
                        // not valid JSON, or a message without a value
                        log.warning("skipping unreadable message at " + position + ": " + e.getMessage());
                        continue;
                    }
                    if (application == null || application.hasMissingFields()) {
                        log.warning("skipping incomplete application at " + position + ": " + record.value());
                        continue;
                    }
                    if (application.hasInvalidValues()) {
                        log.warning("skipping invalid application at " + position + ": " + record.value());
                        continue;
                    }

                    long start = System.nanoTime();
                    RiskScore result = model.predict(application);
                    long micros = (System.nanoTime() - start) / 1_000;
                    producer.send(new ProducerRecord<>(OUTPUT_TOPIC, result.applicationId(),
                            json.writeValueAsString(result)));

                    log.info(String.format(Locale.ROOT, "%s (%s): default probability %.4f, %s risk, scored in %d microseconds",
                            result.applicationId(), position, result.defaultProbability(), result.riskBand(), micros));
                }
            }
        }
    }
}