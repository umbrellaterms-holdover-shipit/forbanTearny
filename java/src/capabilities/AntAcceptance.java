package capabilities;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static capabilities.AntWorkspace.*;

/** Independent planner-owned acceptance fixtures; candidate execution needs explicit run consent.
 * A temporary directory and stripped environment are NOT an operating-system sandbox. */
final class AntAcceptance {
    private AntAcceptance(){}
    static final String FIXTURE="java/tests/SupervisorCorpusIndexIoTest.java";
    static final String PROFILE="corpus-index-io";
    static final List<String> SOURCES=List.of("java/src/capabilities/NativeCorpus.java",
        "java/src/capabilities/CorpusImport.java","java/src/capabilities/CorpusRouting.java","java/src/shared/Json.java");
    record Profile(String fixture,String main,List<String> sources,String success){}
    static Profile profile(Map<?,?> job){
        String name=text(map(job.get("acceptance_test")),"profile");
        return switch(name){
            case PROFILE -> new Profile(FIXTURE,"tests.SupervisorCorpusIndexIoTest",SOURCES,"Supervisor corpus acceptance passed;");
            case "byte-entropy" -> new Profile("java/tests/SupervisorByteMaterialContractTest.java","tests.SupervisorByteMaterialContractTest",List.of("java/src/capabilities/ByteMaterial.java"),"Supervisor acceptance passed; byte-entropy");
            case "graph-identity" -> new Profile("java/tests/SupervisorNativeGraphTraversalContractTest.java","tests.SupervisorNativeGraphTraversalContractTest",List.of("java/src/capabilities/NativeGraphTraversal.java"),"Supervisor acceptance passed; graph-identity");
            case "unicode-language" -> new Profile("java/tests/SupervisorNativeLanguageContractTest.java","tests.SupervisorNativeLanguageContractTest",List.of("java/src/capabilities/NativeLanguage.java"),"Supervisor acceptance passed; unicode-language");
            case "fft-convolution" -> new Profile("java/tests/SupervisorNativeFftContractTest.java","tests.SupervisorNativeFftContractTest",List.of("java/src/capabilities/NativeFft.java"),"Supervisor acceptance passed; fft-convolution");
            case "genetic-reset" -> new Profile("java/tests/SupervisorNativeGeneticsContractTest.java","tests.SupervisorNativeGeneticsContractTest",List.of("java/src/capabilities/NativeGenetics.java","java/src/capabilities/NativeKeflex.java"),"Supervisor acceptance passed; genetic-reset");
            case "randomness-lags" -> new Profile("java/tests/SupervisorNativeRandomnessContractTest.java","tests.SupervisorNativeRandomnessContractTest",List.of("java/src/capabilities/NativeRandomness.java","java/src/capabilities/NativeKeflex.java"),"Supervisor acceptance passed; randomness-lags");
            case "embedding-neighbors" -> new Profile("java/tests/SupervisorNativeEmbeddingsContractTest.java","tests.SupervisorNativeEmbeddingsContractTest",List.of("java/src/capabilities/NativeEmbeddings.java","java/src/capabilities/NativeKeflex.java"),"Supervisor acceptance passed; embedding-neighbors");
            case "quote-snapshot" -> new Profile("java/tests/SupervisorNativeQuoteAnchorsContractTest.java","tests.SupervisorNativeQuoteAnchorsContractTest",List.of("java/src/capabilities/NativeQuoteAnchors.java"),"Supervisor acceptance passed; quote-snapshot");
            case "sparse-large-counts" -> new Profile("java/tests/SupervisorSparseEvidenceContractTest.java","tests.SupervisorSparseEvidenceContractTest",List.of("java/src/capabilities/SparseEvidence.java"),"Supervisor acceptance passed; sparse-large-counts");
            case "word-feedback" -> new Profile("java/tests/SupervisorNativeWordGardenContractTest.java","tests.SupervisorNativeWordGardenContractTest",List.of("java/src/capabilities/NativeWordGarden.java"),"Supervisor acceptance passed; word-feedback");
            case "experiment-observations" -> new Profile("java/tests/SupervisorEvidenceExperimentGameContractTest.java","tests.SupervisorEvidenceExperimentGameContractTest",List.of("java/src/capabilities/EvidenceExperimentGame.java","java/src/capabilities/SparseEvidence.java"),"Supervisor acceptance passed; experiment-observations");
            case "neighborhood-links" -> new Profile("java/tests/SupervisorDocumentNeighborhoodContractTest.java","tests.SupervisorDocumentNeighborhoodContractTest",List.of("java/src/capabilities/DocumentNeighborhood.java","java/src/capabilities/NativeGraphTraversal.java","java/src/capabilities/NativeCorpus.java","java/src/capabilities/CorpusImport.java","java/src/capabilities/CorpusRouting.java","java/src/capabilities/CorpusExploration.java","java/src/shared/Json.java"),"Supervisor acceptance passed; neighborhood-links");
            case "backlog-sound-envelope" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$SoundEnvelope",List.of("java/src/capabilities/SoundEnvelope.java"),"Supervisor acceptance passed; backlog-sound-envelope");
            case "backlog-sound-delay" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$SoundDelay",List.of("java/src/capabilities/SoundDelay.java"),"Supervisor acceptance passed; backlog-sound-delay");
            case "backlog-sound-crossfade" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$SoundCrossfade",List.of("java/src/capabilities/SoundCrossfade.java"),"Supervisor acceptance passed; backlog-sound-crossfade");
            case "backlog-sound-dynamics" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$SoundDynamics",List.of("java/src/capabilities/SoundDynamics.java"),"Supervisor acceptance passed; backlog-sound-dynamics");
            case "backlog-sound-loop" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$SoundLoop",List.of("java/src/capabilities/SoundLoop.java"),"Supervisor acceptance passed; backlog-sound-loop");
            case "backlog-sound-period" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$SoundPeriod",List.of("java/src/capabilities/SoundPeriod.java"),"Supervisor acceptance passed; backlog-sound-period");
            case "backlog-sound-onsets" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$SoundOnsets",List.of("java/src/capabilities/SoundOnsets.java"),"Supervisor acceptance passed; backlog-sound-onsets");
            case "backlog-sound-pan" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$SoundSpatialPan",List.of("java/src/capabilities/SoundSpatialPan.java"),"Supervisor acceptance passed; backlog-sound-pan");
            case "backlog-genome-runs" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$GenomeRuns",List.of("java/src/capabilities/GenomeRuns.java"),"Supervisor acceptance passed; backlog-genome-runs");
            case "backlog-genome-distance" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$GenomeBitDistance",List.of("java/src/capabilities/GenomeBitDistance.java"),"Supervisor acceptance passed; backlog-genome-distance");
            case "backlog-genome-rotation" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$GenomeRotation",List.of("java/src/capabilities/GenomeRotation.java"),"Supervisor acceptance passed; backlog-genome-rotation");
            case "backlog-genome-splice" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$GenomeSplice",List.of("java/src/capabilities/GenomeSplice.java"),"Supervisor acceptance passed; backlog-genome-splice");
            case "backlog-genome-mask" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$GenomeMaskBlend",List.of("java/src/capabilities/GenomeMaskBlend.java"),"Supervisor acceptance passed; backlog-genome-mask");
            case "backlog-genome-motifs" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$GenomeMotifs",List.of("java/src/capabilities/GenomeMotifs.java"),"Supervisor acceptance passed; backlog-genome-motifs");
            case "backlog-genome-bitplanes" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$GenomeBitPlanes",List.of("java/src/capabilities/GenomeBitPlanes.java"),"Supervisor acceptance passed; backlog-genome-bitplanes");
            case "backlog-genome-diversity" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$GenomeDiversity",List.of("java/src/capabilities/GenomeDiversity.java"),"Supervisor acceptance passed; backlog-genome-diversity");
            case "backlog-passage-context" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PassageContext",List.of("java/src/capabilities/PassageContext.java"),"Supervisor acceptance passed; backlog-passage-context");
            case "backlog-passage-ngrams" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PassageNgrams",List.of("java/src/capabilities/PassageNgrams.java"),"Supervisor acceptance passed; backlog-passage-ngrams");
            case "backlog-passage-concordance" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PassageConcordance",List.of("java/src/capabilities/PassageConcordance.java"),"Supervisor acceptance passed; backlog-passage-concordance");
            case "backlog-passage-lines" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PassageLineMap",List.of("java/src/capabilities/PassageLineMap.java"),"Supervisor acceptance passed; backlog-passage-lines");
            case "backlog-passage-overlap" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PassageOverlap",List.of("java/src/capabilities/PassageOverlap.java"),"Supervisor acceptance passed; backlog-passage-overlap");
            case "backlog-passage-selection" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PassageSelection",List.of("java/src/capabilities/PassageSelection.java"),"Supervisor acceptance passed; backlog-passage-selection");
            case "backlog-passage-fusion" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PassageRankFusion",List.of("java/src/capabilities/PassageRankFusion.java"),"Supervisor acceptance passed; backlog-passage-fusion");
            case "backlog-passage-ranges" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PassageRanges",List.of("java/src/capabilities/PassageRanges.java"),"Supervisor acceptance passed; backlog-passage-ranges");
            case "backlog-graph-components" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PlayGraphComponents",List.of("java/src/capabilities/PlayGraphComponents.java"),"Supervisor acceptance passed; backlog-graph-components");
            case "backlog-graph-walk" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PlayGraphWalk",List.of("java/src/capabilities/PlayGraphWalk.java"),"Supervisor acceptance passed; backlog-graph-walk");
            case "backlog-graph-frontier" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PlayGraphFrontier",List.of("java/src/capabilities/PlayGraphFrontier.java"),"Supervisor acceptance passed; backlog-graph-frontier");
            case "backlog-evidence-entropy" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PlayEvidenceEntropy",List.of("java/src/capabilities/PlayEvidenceEntropy.java"),"Supervisor acceptance passed; backlog-evidence-entropy");
            case "backlog-thought-novelty" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PlayNoveltyArchive",List.of("java/src/capabilities/PlayNoveltyArchive.java"),"Supervisor acceptance passed; backlog-thought-novelty");
            case "backlog-population-selection" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PlayPopulationSelection",List.of("java/src/capabilities/PlayPopulationSelection.java"),"Supervisor acceptance passed; backlog-population-selection");
            case "backlog-muscle-signal" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PlayMuscleSignal",List.of("java/src/capabilities/PlayMuscleSignal.java"),"Supervisor acceptance passed; backlog-muscle-signal");
            case "backlog-sensor-history" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PlaySensorHistory",List.of("java/src/capabilities/PlaySensorHistory.java"),"Supervisor acceptance passed; backlog-sensor-history");
            case "instrument-waveform-peaks" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentWavePeaks",List.of("java/src/capabilities/InstrumentWavePeaks.java"),"Supervisor acceptance passed; instrument-waveform-peaks");
            case "instrument-waveform-normalize" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentNormalize",List.of("java/src/capabilities/InstrumentNormalize.java"),"Supervisor acceptance passed; instrument-waveform-normalize");
            case "instrument-waveform-rms" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentRmsTrace",List.of("java/src/capabilities/InstrumentRmsTrace.java"),"Supervisor acceptance passed; instrument-waveform-rms");
            case "instrument-waveform-zero-cross" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentZeroCross",List.of("java/src/capabilities/InstrumentZeroCross.java"),"Supervisor acceptance passed; instrument-waveform-zero-cross");
            case "instrument-waveform-scrub" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentScrub",List.of("java/src/capabilities/InstrumentScrub.java"),"Supervisor acceptance passed; instrument-waveform-scrub");
            case "instrument-waveform-mix" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentClipMix",List.of("java/src/capabilities/InstrumentClipMix.java"),"Supervisor acceptance passed; instrument-waveform-mix");
            case "instrument-waveform-gate" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentNoiseGate",List.of("java/src/capabilities/InstrumentNoiseGate.java"),"Supervisor acceptance passed; instrument-waveform-gate");
            case "instrument-spectrum-bands" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentSpectrumBands",List.of("java/src/capabilities/InstrumentSpectrumBands.java"),"Supervisor acceptance passed; instrument-spectrum-bands");
            case "instrument-sound-tempo" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentBeatIntervals",List.of("java/src/capabilities/InstrumentBeatIntervals.java"),"Supervisor acceptance passed; instrument-sound-tempo");
            case "instrument-sound-seam" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentLoopSeam",List.of("java/src/capabilities/InstrumentLoopSeam.java"),"Supervisor acceptance passed; instrument-sound-seam");
            case "instrument-genome-matrix" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentGenomeMatrix",List.of("java/src/capabilities/InstrumentGenomeMatrix.java"),"Supervisor acceptance passed; instrument-genome-matrix");
            case "instrument-genome-heatmap" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentGenomeHeatmap",List.of("java/src/capabilities/InstrumentGenomeHeatmap.java"),"Supervisor acceptance passed; instrument-genome-heatmap");
            case "instrument-genome-difference" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentGenomeDifference",List.of("java/src/capabilities/InstrumentGenomeDifference.java"),"Supervisor acceptance passed; instrument-genome-difference");
            case "instrument-genome-histogram" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentGenomeHistogram",List.of("java/src/capabilities/InstrumentGenomeHistogram.java"),"Supervisor acceptance passed; instrument-genome-histogram");
            case "instrument-genome-bit-edit" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentGenomeBitEdit",List.of("java/src/capabilities/InstrumentGenomeBitEdit.java"),"Supervisor acceptance passed; instrument-genome-bit-edit");
            case "instrument-genome-tile" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentGenomeTile",List.of("java/src/capabilities/InstrumentGenomeTile.java"),"Supervisor acceptance passed; instrument-genome-tile");
            case "instrument-genome-complement" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentGenomeComplement",List.of("java/src/capabilities/InstrumentGenomeComplement.java"),"Supervisor acceptance passed; instrument-genome-complement");
            case "instrument-genome-transitions" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentGenomeTransitions",List.of("java/src/capabilities/InstrumentGenomeTransitions.java"),"Supervisor acceptance passed; instrument-genome-transitions");
            case "instrument-genome-sample" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentGenomeSample",List.of("java/src/capabilities/InstrumentGenomeSample.java"),"Supervisor acceptance passed; instrument-genome-sample");
            case "instrument-genome-crossover" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentGenomeCrossover",List.of("java/src/capabilities/InstrumentGenomeCrossover.java"),"Supervisor acceptance passed; instrument-genome-crossover");
            case "instrument-passage-highlight" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentHighlightRuns",List.of("java/src/capabilities/InstrumentHighlightRuns.java"),"Supervisor acceptance passed; instrument-passage-highlight");
            case "instrument-passage-wrap" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentPassageWrap",List.of("java/src/capabilities/InstrumentPassageWrap.java"),"Supervisor acceptance passed; instrument-passage-wrap");
            case "instrument-passage-token-spans" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentTokenSpans",List.of("java/src/capabilities/InstrumentTokenSpans.java"),"Supervisor acceptance passed; instrument-passage-token-spans");
            case "instrument-passage-window" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentPassageWindow",List.of("java/src/capabilities/InstrumentPassageWindow.java"),"Supervisor acceptance passed; instrument-passage-window");
            case "instrument-passage-common" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentCommonTerms",List.of("java/src/capabilities/InstrumentCommonTerms.java"),"Supervisor acceptance passed; instrument-passage-common");
            case "instrument-passage-score" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentScoreBars",List.of("java/src/capabilities/InstrumentScoreBars.java"),"Supervisor acceptance passed; instrument-passage-score");
            case "instrument-passage-navigation" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentOccurrenceNav",List.of("java/src/capabilities/InstrumentOccurrenceNav.java"),"Supervisor acceptance passed; instrument-passage-navigation");
            case "instrument-passage-dedup" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentPassageDedup",List.of("java/src/capabilities/InstrumentPassageDedup.java"),"Supervisor acceptance passed; instrument-passage-dedup");
            case "instrument-passage-nearby" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentNearbyHits",List.of("java/src/capabilities/InstrumentNearbyHits.java"),"Supervisor acceptance passed; instrument-passage-nearby");
            case "instrument-passage-coverage" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentEvidenceCoverage",List.of("java/src/capabilities/InstrumentEvidenceCoverage.java"),"Supervisor acceptance passed; instrument-passage-coverage");
            case "instrument-graph-ring" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentGraphRing",List.of("java/src/capabilities/InstrumentGraphRing.java"),"Supervisor acceptance passed; instrument-graph-ring");
            case "instrument-graph-edge-weights" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentEdgeWeights",List.of("java/src/capabilities/InstrumentEdgeWeights.java"),"Supervisor acceptance passed; instrument-graph-edge-weights");
            case "instrument-graph-nearest" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentGraphHit",List.of("java/src/capabilities/InstrumentGraphHit.java"),"Supervisor acceptance passed; instrument-graph-nearest");
            case "instrument-graph-degree" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentGraphDegree",List.of("java/src/capabilities/InstrumentGraphDegree.java"),"Supervisor acceptance passed; instrument-graph-degree");
            case "instrument-graph-path-cost" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentPathCost",List.of("java/src/capabilities/InstrumentPathCost.java"),"Supervisor acceptance passed; instrument-graph-path-cost");
            case "instrument-graph-projection" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentGraphViewport",List.of("java/src/capabilities/InstrumentGraphViewport.java"),"Supervisor acceptance passed; instrument-graph-projection");
            case "instrument-graph-selection" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentGraphSelection",List.of("java/src/capabilities/InstrumentGraphSelection.java"),"Supervisor acceptance passed; instrument-graph-selection");
            case "instrument-body-sensor-scale" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentSensorScale",List.of("java/src/capabilities/InstrumentSensorScale.java"),"Supervisor acceptance passed; instrument-body-sensor-scale");
            case "instrument-body-joint-range" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentJointRange",List.of("java/src/capabilities/InstrumentJointRange.java"),"Supervisor acceptance passed; instrument-body-joint-range");
            case "instrument-body-velocity" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentSensorVelocity",List.of("java/src/capabilities/InstrumentSensorVelocity.java"),"Supervisor acceptance passed; instrument-body-velocity");
            case "instrument-body-energy" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentMuscleWork",List.of("java/src/capabilities/InstrumentMuscleWork.java"),"Supervisor acceptance passed; instrument-body-energy");
            case "instrument-body-episode" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentEpisodeSummary",List.of("java/src/capabilities/InstrumentEpisodeSummary.java"),"Supervisor acceptance passed; instrument-body-episode");
            case "instrument-body-limb-map" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentLimbChannels",List.of("java/src/capabilities/InstrumentLimbChannels.java"),"Supervisor acceptance passed; instrument-body-limb-map");
            case "instrument-experiment-confusion" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentConfusionCounts",List.of("java/src/capabilities/InstrumentConfusionCounts.java"),"Supervisor acceptance passed; instrument-experiment-confusion");
            case "instrument-experiment-learning" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentLearningTrace",List.of("java/src/capabilities/InstrumentLearningTrace.java"),"Supervisor acceptance passed; instrument-experiment-learning");
            case "instrument-experiment-prior" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentEvidencePosterior",List.of("java/src/capabilities/InstrumentEvidencePosterior.java"),"Supervisor acceptance passed; instrument-experiment-prior");
            case "instrument-thought-distance" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentThoughtNovelty",List.of("java/src/capabilities/InstrumentThoughtNovelty.java"),"Supervisor acceptance passed; instrument-thought-distance");
            case "instrument-thought-trails" -> new Profile("java/tests/SupervisorInstrumentReserve.java","tests.SupervisorInstrumentReserve$InstrumentThoughtTrail",List.of("java/src/capabilities/InstrumentThoughtTrail.java"),"Supervisor acceptance passed; instrument-thought-trails");
            default -> throw new IllegalArgumentException("Unknown supervisor acceptance profile");
        };
    }
    static boolean required(Map<?,?> job){return job.containsKey("acceptance_test");}
    static String pin(Map<?,?> job){
        Map<?,?> spec=map(job.get("acceptance_test"));
        if(!spec.keySet().equals(Set.of("profile","fixture_blob")))
            throw new IllegalArgumentException("Unknown supervisor acceptance profile");
        profile(job);
        String pin=text(spec,"fixture_blob");
        if(!pin.matches("[0-9a-f]{40,64}"))throw new IllegalArgumentException("Invalid supervisor fixture pin");
        return pin;
    }
    static void validate(Map<?,?> job){
        pin(job);String impl=profile(job).sources().get(0);
        if(!"code".equals(job.get("kind"))||!List.of(impl).equals(AntColony.strings(job.get("write_scope")))
            ||!List.of(impl).equals(AntColony.strings(job.get("required_files"))))
            throw new IllegalArgumentException("Acceptance implementation scope must exclude fixtures");
    }
    static Map<String,Object> result(String status,String detail){
        return Map.of("status",status,"check","supervisor-acceptance","diagnostics",detail,"reason",detail);
    }
    static Map<String,Object> merge(Map<String,Object> compile,Map<String,Object> test){
        var out=new LinkedHashMap<String,Object>(compile);
        out.put("acceptance",test);
        if(!"passed".equals(test.get("status"))){
            out.put("status",test.get("status"));out.put("reason",test.get("reason"));
            out.put("diagnostics","Supervisor acceptance failure:\n"+test.get("diagnostics"));
        }
        return out;
    }
    static Map<String,Object> staged(AntWorkspace ws,Map<?,?> job,String compiler,Object lock)throws Exception{
        Map<String,byte[]> snapshot;
        synchronized(lock){snapshot=workingJava(ws.root);}
        for(var e:ws.changes.entrySet())if(javaSource(e.getKey())){
            if(e.getValue()==null)snapshot.remove(e.getKey());else snapshot.put(e.getKey(),e.getValue());
        }
        return run(ws.root,ws.folder,job,snapshot,compiler);
    }
    static Map<String,Object> run(Path root,Path folder,Map<?,?> job,Map<String,byte[]> snapshot,String configured)throws Exception{
        String hash=pin(job);Profile profile=profile(job);String fixturePath=profile.fixture();
        // Source of truth is the committed, pinned fixture, never the ant's
        // workspace or a test it generated itself.
        String actual=inventory(root,revision(root)).get(fixturePath);
        if(!hash.equals(actual))return result("blocked","Supervisor fixture pin mismatch");
        byte[] fixture=committedBytes(root,hash);
        if(!Arrays.equals(normalize(fixture),normalize(snapshot.get(fixturePath))))
            return result("blocked","Supervisor fixture differs from committed source");
        Path temp=Files.createTempDirectory("ant-acceptance-");
        try{
            Path source=Files.createDirectory(temp.resolve("source")),classes=Files.createDirectory(temp.resolve("classes"));
            Path empty=Files.createDirectory(temp.resolve("empty")),home=Files.createDirectory(temp.resolve("home"));
            String suffix=System.getProperty("os.name").startsWith("Windows")?".exe":"";
            Path javac=configured==null||configured.isBlank()?Path.of(System.getProperty("java.home"),"bin","javac"+suffix):Path.of(configured);
            javac=javac.toAbsolutePath().normalize();Path java=javac.resolveSibling("java"+suffix);
            if(!Files.isRegularFile(javac)||!Files.isRegularFile(java))return result("blocked","Installed JDK compiler/runtime unavailable");
            List<String> argv=new ArrayList<>(List.of(javac.toString(),"--release","17","-proc:none","-encoding","UTF-8",
                "-classpath",empty.toString(),"-sourcepath",empty.toString(),"-d",classes.toString()));
            for(String path:profile.sources()){
                byte[] bytes=snapshot.get(path);if(bytes==null)return result("blocked","Acceptance source missing: "+path);
                Path target=source.resolve(path);Files.createDirectories(target.getParent());Files.write(target,bytes);argv.add(target.toString());
            }
            Path test=source.resolve(fixturePath);Files.createDirectories(test.getParent());Files.write(test,fixture);argv.add(test.toString());
            Command compilation=AntReviewedTests.boundedProcess(temp,home,argv,120);
            String diagnostics=AntReviewedTests.clean(compilation.output(),temp);
            if(compilation.code()!=0)return result("failed",diagnostics);
            Command execution=AntReviewedTests.boundedProcess(temp,home,List.of(java.toString(),"-ea","-Xmx512m","-Djava.awt.headless=true",
                "-Duser.home="+home,"-Djava.io.tmpdir="+home,"-classpath",classes.toString(),profile.main()),150);
            String output=AntReviewedTests.clean(execution.output(),temp);
            atomic(folder.resolve("acceptance-test.txt"),output.getBytes(StandardCharsets.UTF_8));
            // Normal test failure includes the assertion and stack trace. Do
            // not accept an early zero exit without the fixture's success line.
            boolean passed=execution.code()==0&&output.contains(profile.success());
            return result(passed?"passed":"failed",output.isBlank()?"Acceptance test produced no output":output);
        }catch(IOException e){return result("blocked","Acceptance process unavailable: "+e.getClass().getSimpleName());}
        finally{removeTree(temp);}
    }
}
