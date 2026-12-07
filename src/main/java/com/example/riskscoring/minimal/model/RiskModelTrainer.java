package com.example.riskscoring.minimal.model;

import com.example.riskscoring.minimal.data.LoanGenerator;
import com.example.riskscoring.minimal.domain.LabeledLoan;
import com.example.riskscoring.minimal.domain.LoanApplication;
import com.example.riskscoring.minimal.domain.RiskBand;
import com.example.riskscoring.minimal.domain.RiskScore;
import com.example.riskscoring.minimal.features.LoanApplicationEncoder;
import com.example.riskscoring.minimal.features.TensorEncoder;
import deepnetts.core.DeepNetts;
import deepnetts.data.DataSetItem;
import deepnetts.data.MLDataItem;
import deepnetts.data.TabularDataSet;
import deepnetts.data.norm.Standardizer;
import deepnetts.net.FeedForwardNetwork;
import deepnetts.net.layers.activation.ActivationType;
import deepnetts.net.loss.LossType;
import deepnetts.net.train.opt.OptimizerType;
import deepnetts.tensor.Tensor1D;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Generates data, trains the risk network, saves it and evaluates the saved
 * model on loans it has never seen.
 */
public class RiskModelTrainer {

    /**
     * Number of generated examples for training and testing.
     */
    static final int EXAMPLES = 10_000;

    /**
     * The same seed always generates the same examples and the same starting
     * weights, so every run gives the same results.
     */
    static final long SEED = 42;

    /**
     * Number of inputs: one per feature.
     */
    static final int INPUTS = LoanApplicationEncoder.FEATURE_NAMES.size();

    /**
     * Turns a loan application into the network's 8 inputs.
     */
    private final TensorEncoder<LoanApplication, Tensor1D> encoder = new LoanApplicationEncoder();

    /**
     * Creates a trainer and runs it.
     */
    public static void main(String[] args) throws Exception {
        // the network is small, so one thread trains faster than several threads coordinating
        DeepNetts.getInstance().setMaxThreads(1);

        RiskModelTrainer trainer = new RiskModelTrainer();
        trainer.run();
    }

    /**
     * Generates data, trains the network, saves it, loads it back and tests it.
     */
    void run() throws Exception {
        LoanGenerator generator = new LoanGenerator(SEED);
        List<LabeledLoan> all = generator.generate(EXAMPLES);
        int cut = all.size() * 3 / 4;
        List<LabeledLoan> trainingExamples = all.subList(0, cut);
        List<LabeledLoan> testExamples = all.subList(cut, all.size());

        System.out.println("train: " + trainingExamples.size() + " examples, " + countDefaults(trainingExamples) + " defaulted");
        System.out.println("test:  " + testExamples.size() + " examples, " + countDefaults(testExamples) + " defaulted");

        FeedForwardNetwork network = train(trainingExamples);
        System.out.println("training finished");

        // save is not static: it saves this network, including its scaler
        network.save(RiskModel.MODEL_FILE);
        long bytes = Files.size(Path.of(RiskModel.MODEL_FILE));
        System.out.printf(Locale.ROOT, "saved to %s (%.1f KB)%n", RiskModel.MODEL_FILE, bytes / 1024.0);

        RiskModel model = new RiskModel(RiskModel.MODEL_FILE);
        evaluate(model, generator, testExamples);
        measureSpeed(model, testExamples);
    }

    /**
     * Encodes each example and turns its outcome into the two outputs the
     * network learns.
     */
    TabularDataSet<MLDataItem> toDataSet(List<LabeledLoan> examples) {
        TabularDataSet<MLDataItem> data = new TabularDataSet<>(INPUTS, 2);

        // Deep Netts needs a name for every column: the 8 inputs, then the 2 outputs
        List<String> columns = new ArrayList<>(LoanApplicationEncoder.FEATURE_NAMES);
        columns.add("repaid");
        columns.add("defaulted");
        data.setColumnNames(columns.toArray(new String[0]));

        for (LabeledLoan example : examples) {
            Tensor1D input = encoder.encodeToTensor(example.application());
            Tensor1D target;
            if (example.defaulted()) {
                target = new Tensor1D(0f, 1f);
            } else {
                target = new Tensor1D(1f, 0f);
            }
            data.add(new DataSetItem(input, target));
        }
        return data;
    }

    /**
     * Scales the inputs and trains a network with 8 inputs, 16 hidden neurons
     * and 2 outputs.
     */
    FeedForwardNetwork train(List<LabeledLoan> examples) {
        TabularDataSet<MLDataItem> trainingSet = toDataSet(examples);

        // each input column gets average 0 and standard deviation 1, measured on the training data only
        Standardizer scaler = new Standardizer(trainingSet);
        scaler.apply(trainingSet);

        FeedForwardNetwork network = FeedForwardNetwork.builder()
                .addInputLayer(INPUTS)
                .addFullyConnectedLayer(16, ActivationType.TANH)    // tanh: risk changes smoothly as an input grows
                .addOutputLayer(2, ActivationType.SOFTMAX)          // [repaid, defaulted], adding up to 1
                .lossFunction(LossType.CROSS_ENTROPY)
                .randomSeed(SEED)
                .build();

        // the same application can default or not, so the error never gets close to 0:
        // the training simply stops after 30 passes over the data
        network.getTrainer()
                .setOptimizer(OptimizerType.ADAM)
                .setLearningRate(0.001f)
                .setStopEpochs(30);

        network.train(trainingSet);

        // from now on the network scales every new input itself, in the same way
        network.setNormalizer(scaler);
        return network;
    }

    /**
     * Tests the saved model on loans it has never seen. For each risk band it
     * compares the predicted share of defaults with the share that really
     * defaulted. Then it compares how well the model, a hand-written rule and
     * the hidden rule rank the loans.
     */
    void evaluate(RiskModel model, LoanGenerator generator, List<LabeledLoan> examples) {
        int bands = RiskBand.values().length;
        int[] loans = new int[bands];          // loans in each band
        int[] defaults = new int[bands];       // of them, really defaulted
        double[] predicted = new double[bands]; // sum of the predicted probabilities

        double[] modelScores = new double[examples.size()];
        double[] ruleScores = new double[examples.size()];
        double[] bestScores = new double[examples.size()];
        boolean[] defaulted = new boolean[examples.size()];

        for (int i = 0; i < examples.size(); i++) {
            LabeledLoan example = examples.get(i);
            LoanApplication application = example.application();
            RiskScore result = model.predict(application);
            int band = result.riskBand().ordinal();
            loans[band]++;
            predicted[band] += result.defaultProbability();
            if (example.defaulted()) {
                defaults[band]++;
            }
            modelScores[i] = result.defaultProbability();
            ruleScores[i] = handWrittenRule(application);
            bestScores[i] = generator.defaultProbability(application);
            defaulted[i] = example.defaulted();
        }

        String[] ranges = {
            String.format(Locale.ROOT, "below %.2f", RiskModel.MEDIUM_RISK_FROM),
            String.format(Locale.ROOT, "%.2f to %.2f", RiskModel.MEDIUM_RISK_FROM, RiskModel.HIGH_RISK_FROM),
            String.format(Locale.ROOT, "%.2f and above", RiskModel.HIGH_RISK_FROM)};

        System.out.println("band     probability       loans   predicted   really defaulted");
        for (RiskBand band : RiskBand.values()) {
            int b = band.ordinal();
            System.out.printf(Locale.ROOT, "%-8s %-15s %7d   %8.1f%%   %15.1f%%%n", band, ranges[b], loans[b],
                    100 * predicted[b] / Math.max(1, loans[b]), 100.0 * defaults[b] / Math.max(1, loans[b]));
        }

        System.out.println();
        System.out.println("strategy                         ROC AUC");
        printRow("rule: late payments + cards", rocAuc(ruleScores, defaulted));
        printRow("Deep Netts model", rocAuc(modelScores, defaulted));
        printRow("best possible (hidden rule)", rocAuc(bestScores, defaulted));
        System.out.println("ROC AUC: chance that a defaulted loan scores higher than a repaid one, 0.5 = guessing");
    }

    /**
     * A risk score a person could write without machine learning: more late
     * payments and more used credit mean more risk. Only the order of the
     * scores matters for ROC AUC, so it does not need to be a probability.
     */
    private double handWrittenRule(LoanApplication a) {
        return a.latePaymentsLast2Years() + a.creditUtilization();
    }

    /**
     * Times one prediction per test loan, the same call the scoring service
     * makes for every Kafka message.
     */
    void measureSpeed(RiskModel model, List<LabeledLoan> examples) {
        // a first pass lets the JVM compile the code to machine code; only the second pass is timed
        for (LabeledLoan example : examples) {
            model.predict(example.application());
        }
        long start = System.nanoTime();
        for (LabeledLoan example : examples) {
            model.predict(example.application());
        }
        long nanos = System.nanoTime() - start;
        System.out.println();
        System.out.printf(Locale.ROOT, "scored %,d loans in %.1f ms: %.1f microseconds per loan, inside this JVM%n",
                examples.size(), nanos / 1e6, nanos / 1e3 / examples.size());
    }

    /**
     * Compares every defaulted loan with every repaid loan and counts how
     * often the defaulted one got the higher score. A tie counts half.
     */
    private double rocAuc(double[] scores, boolean[] defaulted) {
        double wins = 0;
        long pairs = 0;
        for (int i = 0; i < scores.length; i++) {
            if (!defaulted[i]) {
                continue;
            }
            for (int j = 0; j < scores.length; j++) {
                if (defaulted[j]) {
                    continue;
                }
                if (scores[i] > scores[j]) {
                    wins += 1;
                } else if (scores[i] == scores[j]) {
                    wins += 0.5;
                }
                pairs++;
            }
        }
        return wins / pairs;
    }

    private void printRow(String strategy, double auc) {
        System.out.printf(Locale.ROOT, "%-30s %8.3f%n", strategy, auc);
    }

    /**
     * Counts the defaulted loans in a list.
     */
    private int countDefaults(List<LabeledLoan> examples) {
        int counter = 0;
        for (LabeledLoan example : examples) {
            if (example.defaulted()) {
                counter++;
            }
        }
        return counter;
    }
}
