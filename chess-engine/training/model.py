"""The Nova network: a squeeze-and-excitation residual tower with three heads."""
import torch
import torch.nn as nn
import torch.nn.functional as F

PLANES = 60
POLICY_SIZE = 64 * 64 + 72


class SqueezeExcite(nn.Module):
    def __init__(self, c, ratio=4):
        super().__init__()
        self.down = nn.Linear(c, c // ratio)
        self.up = nn.Linear(c // ratio, 2 * c)

    def forward(self, x):
        w = self.up(F.relu(self.down(x.mean((2, 3)))))
        scale, shift = w[:, :, None, None].chunk(2, 1)
        return x * torch.sigmoid(scale) + shift


class Block(nn.Module):
    def __init__(self, c):
        super().__init__()
        self.conv1 = nn.Conv2d(c, c, 3, padding=1, bias=False)
        self.bn1 = nn.BatchNorm2d(c)
        self.conv2 = nn.Conv2d(c, c, 3, padding=1, bias=False)
        self.bn2 = nn.BatchNorm2d(c)
        self.se = SqueezeExcite(c)
        nn.init.zeros_(self.bn2.weight)  # each block starts as the identity

    def forward(self, x):
        y = F.relu(self.bn1(self.conv1(x)))
        return F.relu(x + self.se(self.bn2(self.conv2(y))))


class NovaNet(nn.Module):
    """planes [N,60,8,8] -> policy logits [N,4168], WDL logits [N,3], moves left [N,1]."""

    def __init__(self, channels=96, blocks=8, policy_dim=64):
        super().__init__()
        self.config = dict(channels=channels, blocks=blocks, policy_dim=policy_dim)
        self.stem = nn.Sequential(nn.Conv2d(PLANES, channels, 3, padding=1, bias=False), nn.BatchNorm2d(channels), nn.ReLU())
        self.tower = nn.Sequential(*[Block(channels) for _ in range(blocks)])
        # Policy: score every (from, to) pair with attention between squares.
        self.p_embed = nn.Conv2d(channels, channels, 1)
        self.p_from = nn.Linear(channels, policy_dim)
        self.p_to = nn.Linear(channels, policy_dim)
        self.p_under = nn.Linear(channels, 9)  # N/B/R times capture-left/push/capture-right
        self.v_conv = nn.Sequential(nn.Conv2d(channels, 32, 1, bias=False), nn.BatchNorm2d(32), nn.ReLU())
        self.v_fc = nn.Linear(32 * 64, 128)
        self.v_wdl = nn.Linear(128, 3)
        self.v_moves = nn.Linear(128, 1)
        self.scale = policy_dim ** -0.5

    def forward(self, x):
        x = self.tower(self.stem(x))
        t = F.relu(self.p_embed(x)).flatten(2).transpose(1, 2)  # [N,64,C]
        base = torch.matmul(self.p_from(t), self.p_to(t).transpose(1, 2)) * self.scale
        # under-promotions start from our seventh rank (squares 48-55); index = piece*24 + file*3 + direction
        under = self.p_under(t[:, 48:56]).reshape(-1, 8, 3, 3).permute(0, 2, 1, 3)
        policy = torch.cat([base.flatten(1), under.flatten(1)], 1)
        h = F.relu(self.v_fc(self.v_conv(x).flatten(1)))
        return policy, self.v_wdl(h), F.softplus(self.v_moves(h))


def load_net(path):
    ck = torch.load(path, map_location="cpu", weights_only=True)
    net = NovaNet(**ck["config"])
    net.load_state_dict(ck["ema"] if "ema" in ck else ck["model"])
    return net.eval()
