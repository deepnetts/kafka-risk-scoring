package com.example.riskscoring.minimal.model;

import com.example.riskscoring.minimal.domain.LoanApplication;
import com.example.riskscoring.minimal.domain.RiskBand;
import com.example.riskscoring.minimal.domain.RiskScore;
import com.example.riskscoring.minimal.features.LoanApplicationEncoder;
import com.example.riskscoring.minimal.features.TensorEncoder;
import deepnetts.net.FeedForwardNetwork;
import deepnetts.tensor.Tensor1D;
import java.io.IOException;

/**
 * A trained risk network, loaded from a file, that scores loan applications.
 * The training happens in RiskModelTrainer. A network keeps intermediate
 * results in its layers, so call predict from one thread at a time.
 */
public class RiskModel {

    /**
     * The file the trained network is saved to and loaded from, in the
     * project folder.
     */
    public static final String MODEL_FILE = "risk-model.dnet";

    /**
     * An application is MEDIUM risk from this default probability. The limits
     * are example values chosen by the business, not by the network.
     */
    static final double MEDIUM_RISK_FROM = 0.10;

    /**
     * An application is HIGH risk from this default probability.
     */
    static final double HIGH_RISK_FROM = 0.25;

    /**
     * Position of the default output: the network answers [repaid, defaulted].
     */
    private static final int DEFAULTED = 1;

    private final FeedForwardNetwork network;
    private final TensorEncoder<LoanApplication, Tensor1D> encoder = new LoanApplicationEncoder();

    /**
     * Loads a trained network, including the scaler it was trained with.
     */
    public RiskModel(String modelFile) throws IOException, ClassNotFoundException {
        // load is static: there is no network object yet, load creates it from the file
        this.network = FeedForwardNetwork.load(modelFile, FeedForwardNetwork.class);
    }

    /**
     * Scores one application. The network scales the inputs itself, with the
     * scaler saved in the model file.
     */
    public RiskScore predict(LoanApplication application) {
        Tensor1D input = encoder.encodeToTensor(application);
        float probability = network.predict(input).getValues()[DEFAULTED];
        return new RiskScore(application.applicationId(), probability, riskBand(probability));
    }

    /**
     * The group a probability falls into: HIGH from HIGH_RISK_FROM, MEDIUM
     * from MEDIUM_RISK_FROM, otherwise LOW.
     */
    private RiskBand riskBand(double probability) {
        if (probability >= HIGH_RISK_FROM) {
            return RiskBand.HIGH;
        }
        if (probability >= MEDIUM_RISK_FROM) {
            return RiskBand.MEDIUM;
        }
        return RiskBand.LOW;
    }
}