package org.nft_server.report;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.nft_server.model.Finding;
import org.nft_server.model.ScanReport;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * JSON 报告。结构化输出便于二次处理/CI 集成。
 */
public class JsonReporter {

    public String toJson(ScanReport report) {
        JsonObject root = new JsonObject();
        root.addProperty("jar", report.getJarPath());
        root.addProperty("classCount", report.getClassCount());
        root.addProperty("methodCount", report.getMethodCount());
        root.addProperty("highestRisk", report.highestRisk().name());

        JsonArray findings = new JsonArray();
        for (Finding f : report.getFindings()) {
            JsonObject o = new JsonObject();
            o.addProperty("source", f.getSource().name());
            o.addProperty("category", f.getCategory());
            o.addProperty("risk", f.getRisk().name());
            o.addProperty("class", f.getClassName());
            o.addProperty("method", f.getMethodName());
            o.addProperty("desc", f.getMethodDesc());
            o.addProperty("line", f.getLineNumber());
            o.addProperty("evidence", f.getEvidence());
            findings.add(o);
        }
        root.add("findings", findings);

        JsonArray ai = new JsonArray();
        for (ScanReport.AiEvaluation e : report.getAiEvaluations()) {
            JsonObject o = new JsonObject();
            o.addProperty("target", e.target);
            o.addProperty("risk", e.risk == null ? "INFO" : e.risk.name());
            o.addProperty("verdict", e.verdict);
            o.addProperty("explanation", e.explanation);
            ai.add(o);
        }
        root.add("aiEvaluations", ai);

        JsonArray errors = new JsonArray();
        report.getErrors().forEach(errors::add);
        root.add("errors", errors);

        return new GsonBuilder().setPrettyPrinting().create().toJson(root);
    }

    public void write(ScanReport report, Path out) throws IOException {
        Files.writeString(out, toJson(report), StandardCharsets.UTF_8);
    }
}
