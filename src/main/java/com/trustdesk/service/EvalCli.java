package com.trustdesk.service;

import com.trustdesk.agent.AgentCore;
import com.trustdesk.agent.EvalReport;
import com.trustdesk.config.TrustDeskProperties;
import com.trustdesk.util.Dates;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * `./gradlew runEval` (or `java -jar trustdesk.jar --eval`): runs the evaluation once, prints the summary,
 * optionally writes a Markdown report, and exits non-zero if any case failed.
 */
@Component
@Order(2)
public class EvalCli implements ApplicationRunner {
    private final EvalService eval;
    private final AgentCore core;
    private final TrustDeskProperties props;
    private final ConfigurableApplicationContext ctx;

    public EvalCli(EvalService eval, AgentCore core, TrustDeskProperties props, ConfigurableApplicationContext ctx) {
        this.eval = eval;
        this.core = core;
        this.props = props;
        this.ctx = ctx;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        if (!args.containsOption("eval")) return;
        EvalService.Outcome o = eval.execute();
        System.out.println(EvalReport.console(o.metrics(), o.results()));

        String path = props.eval().reportPath();
        if (path != null && !path.isBlank()) {
            String md = EvalReport.markdown(core.primary().name(), core.primary().model(), Dates.nowIso(), o.metrics(),
                    o.results());
            Files.createDirectories(Path.of(path).toAbsolutePath().getParent());
            Files.writeString(Path.of(path), md);
            System.out.println("Report written to " + path);
        }
        boolean allPassed = o.results().stream().allMatch(r -> r.passed());
        int code = SpringApplication.exit(ctx, () -> allPassed ? 0 : 1);
        System.exit(code);
    }
}
