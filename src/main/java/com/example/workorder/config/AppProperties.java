package com.example.workorder.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 集中管理 JWT、SLA 时限与 MQ 开关配置，避免散落 @Value 字符串。
 */
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private Jwt jwt = new Jwt();
    private Sla sla = new Sla();
    private Mq mq = new Mq();

    public Jwt getJwt() { return jwt; }
    public void setJwt(Jwt jwt) { this.jwt = jwt; }

    public Sla getSla() { return sla; }
    public void setSla(Sla sla) { this.sla = sla; }

    public Mq getMq() { return mq; }
    public void setMq(Mq mq) { this.mq = mq; }

    public static class Jwt {
        private String secret = "workorder-sla-dev-secret-key-must-be-at-least-32-bytes-long!";
        private long expireMinutes = 120;

        public String getSecret() { return secret; }
        public void setSecret(String secret) { this.secret = secret; }

        public long getExpireMinutes() { return expireMinutes; }
        public void setExpireMinutes(long expireMinutes) { this.expireMinutes = expireMinutes; }
    }

    public static class Sla {
        private long urgentSeconds = 900;
        private long highSeconds = 1800;
        private long normalSeconds = 7200;
        private long lowSeconds = 14400;

        public long getUrgentSeconds() { return urgentSeconds; }
        public void setUrgentSeconds(long urgentSeconds) { this.urgentSeconds = urgentSeconds; }

        public long getHighSeconds() { return highSeconds; }
        public void setHighSeconds(long highSeconds) { this.highSeconds = highSeconds; }

        public long getNormalSeconds() { return normalSeconds; }
        public void setNormalSeconds(long normalSeconds) { this.normalSeconds = normalSeconds; }

        public long getLowSeconds() { return lowSeconds; }
        public void setLowSeconds(long lowSeconds) { this.lowSeconds = lowSeconds; }
    }

    public static class Mq {
        private boolean enabled = false;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
    }
}
