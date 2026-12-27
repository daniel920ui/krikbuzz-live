package com.krikbuzz.cricket;

import static com.krikbuzz.cricket.RealMatchDtos.*;

import com.krikbuzz.exception.ApiException;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/cricket")
public class RealMatchController {

    private final RealMatches matches;
    private final RealMatchInsightService insights;

    public RealMatchController(RealMatches matches, RealMatchInsightService insights) {
        this.matches = matches;
        this.insights = insights;
    }

    @GetMapping("/matches")
    public List<Snapshot<Summary>> list() {
        return matches.all();
    }

    @GetMapping("/matches/{id}")
    public Snapshot<Details> details(@PathVariable long id) {
        if (id <= 0) {
            throw new ApiException(400, "Invalid real match ID");
        }
        return matches.details(id);
    }

    @PostMapping("/matches/{id}/insight")
    public Insight explain(@PathVariable long id) {
        if (id <= 0) {
            throw new ApiException(400, "Invalid real match ID");
        }
        return insights.explain(matches.details(id));
    }
}
