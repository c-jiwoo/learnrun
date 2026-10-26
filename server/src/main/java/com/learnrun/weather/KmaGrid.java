package com.learnrun.weather;

/** 기상청 동네예보 5km 격자 좌표. 외부 제공자에는 원본 위경도 대신 이 값만 보낸다. */
public record KmaGrid(int nx, int ny) {}
