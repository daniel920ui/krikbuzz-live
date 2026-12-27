package com.krikbuzz.dto;

import java.util.List;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public class ApiDtos {
    public record BallDto(int seq,String matchId,int innings,int over,int ball,int runs,int wickets,String commentary,String commentarySource,
                          boolean legal,String batsman,String bowler,Integer batsmanRuns) {}
    public record BallsResponse(List<BallDto> balls) {}
    public record PredictionRequest(@Min(1) int innings,@Min(0) int over,@Pattern(regexp="0-5|6-10|11\\+") String bucket) {}
    public record ChatRequest(@NotBlank String text) {}
    public record QuestionRequest(@NotBlank String question) {}
    public record AnswerResponse(String answer) {}
    public record ChatDto(String id,String username,String text,String createdAt) {}
    public record LeaderboardDto(int rank,String username,int totalPoints,int correctPredictions,double accuracy) {}
}
