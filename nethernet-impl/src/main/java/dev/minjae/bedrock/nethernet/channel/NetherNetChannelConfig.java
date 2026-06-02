package dev.minjae.bedrock.nethernet.channel;

import io.netty.channel.ChannelOption;
import io.netty.channel.DefaultChannelConfig;
import java.util.Map;

public class NetherNetChannelConfig extends DefaultChannelConfig {

    public NetherNetChannelConfig(NetherNetChannel channel) {
        super(channel);
    }

    @Override
    public Map<ChannelOption<?>, Object> getOptions() {
        return getOptions(super.getOptions());
    }

    @Override
    public <T> boolean setOption(ChannelOption<T> option, T value) {
        return super.setOption(option, value);
    }
}
