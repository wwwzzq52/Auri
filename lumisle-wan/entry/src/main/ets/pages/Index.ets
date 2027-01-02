import { deviceInfo, batteryInfo, thermal } from '@kit.BasicServicesKit';
import { hidebug } from '@kit.PerformanceAnalysisKit';
import statvfs from '@ohos.file.statvfs';
import fileIo from '@ohos.file.fs';
import display from '@ohos.display';
import sensor from '@ohos.sensor';
import { connection } from '@kit.NetworkKit';
import { common } from '@kit.AbilityKit';
import { geoLocationManager } from '@kit.LocationKit';
import { camera } from '@kit.CameraKit';
import { audio } from '@kit.AudioKit';

// Lumisle 复刻（wan 专属）：布局/配色照截图，数据全部走鸿蒙系统接口读容器环境，
// 读不到显示 —，不写死任何机型。

interface EntryItem {
  key: string;
  icon: string;
  title: string;
  sub: string;
}

interface RowItem {
  k: string;
  v: string;
}

const ENTRIES: EntryItem[] = [
  { key: 'device', icon: '▦', title: '设备', sub: '身份 · 型号 · 硬件' },
  { key: 'system', icon: '⚙', title: '系统', sub: '版本 · 构建 · 安全' },
  { key: 'chip', icon: '⧉', title: '芯片', sub: '核心 · GPU · Vulkan' },
  { key: 'sensor', icon: '≋', title: '传感器', sub: '光照 · 姿态 · 健康' },
  { key: 'screen', icon: '▭', title: '屏幕', sub: '分辨率 · 刷新率 · 亮度' },
  { key: 'battery', icon: '▬', title: '电池', sub: '电量 · 充电档案' },
  { key: 'network', icon: '≀', title: '网络', sub: 'Wi-Fi · 蜂窝 · IP' },
  { key: 'location', icon: '➤', title: '定位', sub: '坐标 · 精度 · 地址' },
  { key: 'storage', icon: '◎', title: '存储', sub: '容量 · 沙箱 · 缓存' },
  { key: 'memory', icon: '▤', title: '内存', sub: '物理 · 可用 · 交换' },
  { key: 'camera', icon: '◉', title: '相机', sub: '镜头 · 格式 · 闪光灯' },
  { key: 'audio', icon: '♪', title: '音频', sub: '扬声器 · 麦克风 · 音量' },
  { key: 'ability', icon: '⠿', title: '能力', sub: '系统能力雷达' },
  { key: 'tools', icon: '✂', title: '工具', sub: '环境光 · 分贝 · 触感 · 纯色' },
  { key: 'appearance', icon: '◐', title: '外观', sub: '主题 · 玻璃 · 动效' },
  { key: 'card', icon: '▭', title: '卡片', sub: '桌面组件' },
  { key: 'about', icon: 'ⓘ', title: '关于', sub: '版本 · 致谢 · 边界' },
];

function s(v: string): string {
  return v !== undefined && v !== null && v.length > 0 ? v : '—';
}

function gb(bytes: number): string {
  if (bytes <= 0) {
    return '—';
  }
  return (bytes / 1000000000).toFixed(1) + ' GB';
}

@Builder
function emptyContent() {
}

@Component
struct GlassCard {
  @BuilderParam content: () => void = emptyContent;

  build() {
    Column() {
      this.content()
    }
    .width('100%')
    .padding(18)
    .borderRadius(28)
    .backgroundColor('rgba(16,22,44,0.72)')
    .border({ width: 1, color: 'rgba(130,170,255,0.22)' })
    .shadow({ radius: 24, color: 'rgba(40,90,220,0.25)', offsetY: 6 })
  }
}

@Entry
@Component
struct Index {
  @State tab: number = 0;
  @State detail: string = '';
  @State clock: string = '';
  @State soc: number = -1;
  @State cpuPct: number = -1;
  @State memPct: number = -1;
  @State memAvailGB: string = '—';
  @State battTemp: string = '—';
  @State freeStore: string = '—';
  @State totalStore: string = '—';
  @State powerW: string = '—';
  @State voltV: string = '—';
  @State currMa: string = '—';
  @State chargeState: string = '电池供电';
  @State lightLux: string = '—';
  @State cores: string = '—';
  @State refreshHz: string = '—';
  @State powerHist: number[] = [];
  @State cpuHist: number[] = [];
  @State sensorRows: RowItem[] = [];
  @State netRows: RowItem[] = [];
  @State extraRows: RowItem[] = [];
  private timer: number = -1;
  private ctx: common.UIAbilityContext | undefined = undefined;

  aboutToAppear(): void {
    this.ctx = getContext(this) as common.UIAbilityContext;
    this.refresh();
    this.subscribeSensors();
    this.timer = setInterval(() => {
      this.refresh();
    }, 1000);
  }

  aboutToDisappear(): void {
    if (this.timer >= 0) {
      clearInterval(this.timer);
    }
    try {
      sensor.off(sensor.SensorId.AMBIENT_LIGHT);
    } catch (e) {
    }
  }

  subscribeSensors(): void {
    try {
      sensor.on(sensor.SensorId.AMBIENT_LIGHT, (data: sensor.LightResponse) => {
        this.lightLux = Math.round(data.intensity).toString() + ' lx';
      });
    } catch (e) {
    }
  }

  readProc(path: string): string {
    try {
      return fileIo.readTextSync(path);
    } catch (e) {
      return '';
    }
  }

  refresh(): void {
    const now: Date = new Date();
    const hh: string = now.getHours().toString().padStart(2, '0');
    const mm: string = now.getMinutes().toString().padStart(2, '0');
    this.clock = hh + ':' + mm;
    try {
      this.soc = batteryInfo.batterySOC;
      this.battTemp = (batteryInfo.batteryTemperature / 10).toFixed(1) + ' °C';
      const v: number = batteryInfo.voltage / 1000000;
      const c: number = batteryInfo.nowCurrent;
      this.voltV = v > 0 ? v.toFixed(3) + ' V' : '—';
      this.currMa = c !== 0 ? c.toString() + ' mA' : '—';
      if (v > 0 && c !== 0) {
        const w: number = Math.abs(v * c / 1000);
        this.powerW = w.toFixed(2) + ' W';
        const h: number[] = this.powerHist.slice(-29);
        h.push(w);
        this.powerHist = h;
      }
      const cs: batteryInfo.BatteryChargeState = batteryInfo.chargingStatus;
      this.chargeState = cs === batteryInfo.BatteryChargeState.ENABLE ? '充电中' :
        cs === batteryInfo.BatteryChargeState.FULL ? '已充满' : '电池供电';
    } catch (e) {
    }
    try {
      const u: number = hidebug.getSystemCpuUsage();
      if (u >= 0) {
        this.cpuPct = Math.round(u * 100);
        const h: number[] = this.cpuHist.slice(-29);
        h.push(u);
        this.cpuHist = h;
      }
    } catch (e) {
    }
    // 内存/CPU核数：尝试读容器 /proc，读不到保持 —
    const mem: string = this.readProc('/proc/meminfo');
    if (mem.length > 0) {
      const total: number = this.procKb(mem, 'MemTotal:');
      const avail: number = this.procKb(mem, 'MemAvailable:');
      if (total > 0 && avail >= 0) {
        this.memPct = Math.round((1 - avail / total) * 100);
        this.memAvailGB = (avail / 1048576).toFixed(2) + ' GB 可用';
      }
    }
    const stat: string = this.readProc('/proc/stat');
    if (stat.length > 0) {
      let n: number = 0;
      const lines: string[] = stat.split('\n');
      for (let i: number = 0; i < lines.length; i++) {
        if (/^cpu\d+/.test(lines[i])) {
          n++;
        }
      }
      if (n > 0) {
        this.cores = n.toString() + ' 核';
      }
    }
    try {
      if (this.ctx !== undefined) {
        const free: number = Number(statvfs.getFreeSizeSync(this.ctx.filesDir));
        const total: number = Number(statvfs.getTotalSizeSync(this.ctx.filesDir));
        this.freeStore = gb(free);
        this.totalStore = gb(total);
      }
    } catch (e) {
    }
    try {
      const d: display.Display = display.getDefaultDisplaySync();
      this.refreshHz = d.refreshRate.toString() + ' Hz';
    } catch (e) {
    }
  }

  procKb(text: string, key: string): number {
    const lines: string[] = text.split('\n');
    for (let i: number = 0; i < lines.length; i++) {
      if (lines[i].indexOf(key) === 0) {
        const parts: string[] = lines[i].split(/\s+/);
        return Number(parts[1]);
      }
    }
    return -1;
  }

  modelName(): string {
    const m: string = s(deviceInfo.marketName);
    return m !== '—' ? m : s(deviceInfo.productModel);
  }

  osName(): string {
    const n: string = s(deviceInfo.distributionOSName);
    const v: string = s(deviceInfo.distributionOSVersion);
    return (n !== '—' ? n : 'HarmonyOS') + ' ' + v;
  }

  lightDesc(): string {
    if (this.lightLux === '—') {
      return '环境光 —';
    }
    const lx: number = parseInt(this.lightLux);
    const scene: string = lx < 50 ? '昏暗' : lx < 500 ? '室内' : lx < 5000 ? '明亮' : '户外';
    return '环境光 ' + this.lightLux + ' · ' + scene;
  }

  // ---------- 通用玻璃组件 ----------
  @Builder
  Ring(pct: number, label: string, color: string, size: number) {
    Stack() {
      Progress({ value: pct < 0 ? 0 : pct, total: 100, type: ProgressType.Ring })
        .width(size)
        .height(size)
        .color(color)
        .backgroundColor('rgba(120,140,190,0.25)')
        .style({ strokeWidth: 9 })
      Column() {
        Text(pct < 0 ? '—' : pct.toString() + '%')
          .fontSize(size * 0.24)
          .fontWeight(FontWeight.Bold)
          .fontColor('#FFFFFF')
        if (label.length > 0) {
          Text(label).fontSize(12).fontColor('#9FB4D8')
        }
      }
    }
  }

  @Builder
  Stat(value: string, label: string) {
    Column() {
      Text(value).fontSize(21).fontWeight(FontWeight.Bold).fontColor('#FFFFFF')
      Text(label).fontSize(12).fontColor('#8FA3C8').margin({ top: 2 })
    }
    .layoutWeight(1)
  }

  @Builder
  Chip(text: string) {
    Text(text)
      .fontSize(12)
      .fontColor('#B9CBEA')
      .padding({ left: 12, right: 12, top: 6, bottom: 6 })
      .borderRadius(16)
      .backgroundColor('rgba(30,42,78,0.75)')
      .border({ width: 1, color: 'rgba(130,170,255,0.25)' })
  }

  @Builder
  EntryCard(item: EntryItem) {
    Column() {
      Stack() {
        Circle().width(62).height(62)
          .fill('rgba(24,34,66,0.85)')
          .stroke('rgba(140,180,255,0.45)')
          .strokeWidth(1)
        Text(item.icon).fontSize(26).fontColor('#DCE9FF')
      }
      Text(item.title).fontSize(17).fontColor('#FFFFFF').margin({ top: 10 })
      Text(item.sub).fontSize(11).fontColor('#7E93BC').margin({ top: 4 })
    }
    .layoutWeight(1)
    .padding({ top: 20, bottom: 20 })
    .borderRadius(26)
    .backgroundColor('rgba(13,19,40,0.78)')
    .border({ width: 1, color: 'rgba(130,170,255,0.18)' })
    .onClick(() => {
      this.openDetail(item.key);
    })
  }

  @Builder
  EntryGrid(keys: string[]) {
    Column({ space: 12 }) {
      ForEach(this.pairs(keys), (pair: EntryItem[]) => {
        Row({ space: 12 }) {
          this.EntryCard(pair[0])
          if (pair.length > 1) {
            this.EntryCard(pair[1])
          } else {
            Column().layoutWeight(1)
          }
        }
      }, (pair: EntryItem[]) => pair[0].key)
    }
    .width('100%')
  }

  pairs(keys: string[]): EntryItem[][] {
    const items: EntryItem[] = ENTRIES.filter((e: EntryItem) => keys.indexOf(e.key) >= 0);
    const out: EntryItem[][] = [];
    for (let i: number = 0; i < items.length; i += 2) {
      out.push(items.slice(i, i + 2));
    }
    return out;
  }

  @Builder
  SectionHead(title: string, sub: string) {
    Row() {
      Text('▎').fontSize(18).fontColor('#FFFFFF')
      Text(title).fontSize(20).fontWeight(FontWeight.Bold).fontColor('#FFFFFF')
        .margin({ left: 6, right: 10 })
      Text(sub).fontSize(13).fontColor('#8FA3C8')
    }
    .width('100%')
    .margin({ top: 18, bottom: 12 })
  }

  @Builder
  TopCard(icon: string, title: string, sub: string, badge: string,
    v1: string, l1: string, v2: string, l2: string,
    v3: string, l3: string, v4: string, l4: string) {
    GlassCard() {
      Row() {
        Stack() {
          Circle().width(58).height(58).fill('rgba(70,100,160,0.55)')
          Text(icon).fontSize(24).fontColor('#FFFFFF')
        }
        Column() {
          Text(title).fontSize(22).fontWeight(FontWeight.Bold).fontColor('#FFFFFF')
          Text(sub).fontSize(13).fontColor('#8FA3C8').margin({ top: 2 })
        }
        .alignItems(HorizontalAlign.Start)
        .margin({ left: 14 })
        .layoutWeight(1)
        Text(badge).fontSize(13).fontColor('#A9C6F5')
          .padding({ left: 14, right: 14, top: 6, bottom: 6 })
          .borderRadius(16)
          .border({ width: 1, color: 'rgba(140,180,255,0.4)' })
      }
      .width('100%')
      Row() {
        this.Stat(v1, l1)
        this.Stat(v2, l2)
        this.Stat(v3, l3)
        this.Stat(v4, l4)
      }
      .width('100%')
      .margin({ top: 18 })
    }
  }

  // ---------- 概览 ----------
  @Builder
  OverviewPage() {
    Column({ space: 14 }) {
      GlassCard() {
        Row() {
          this.Chip('DEVICE ATLAS')
          Blank().width(10)
          this.Chip(this.chargeState)
          Blank()
          Text(this.clock).fontSize(14).fontColor('#B9CBEA')
        }
        .width('100%')
        Text(this.modelName()).fontSize(30).fontWeight(FontWeight.Bold)
          .fontColor('#FFFFFF').margin({ top: 16 })
        Text(this.osName()).fontSize(14).fontColor('#8FA3C8').margin({ top: 4 })
        Row() {
          this.Ring(this.soc, '电量', '#8FC3F5', 118)
          Column() {
            Text(this.cpuPct < 0 ? '—' : this.cpuPct.toString() + '%')
              .fontSize(22).fontWeight(FontWeight.Bold).fontColor('#FFFFFF')
            Text('CPU 占用').fontSize(12).fontColor('#8FA3C8')
            Text(this.memPct < 0 ? '—' : this.memPct.toString() + '%')
              .fontSize(22).fontWeight(FontWeight.Bold).fontColor('#FFFFFF')
              .margin({ top: 14 })
            Text('内存占用').fontSize(12).fontColor('#8FA3C8')
          }
          .alignItems(HorizontalAlign.Start)
          .margin({ left: 18 })
          .layoutWeight(1)
          Column() {
            Text(this.battTemp).fontSize(22).fontWeight(FontWeight.Bold).fontColor('#FFFFFF')
            Text('电池温度').fontSize(12).fontColor('#8FA3C8')
            Text(this.freeStore).fontSize(22).fontWeight(FontWeight.Bold)
              .fontColor('#FFFFFF').margin({ top: 14 })
            Text('可用存储').fontSize(12).fontColor('#8FA3C8')
          }
          .alignItems(HorizontalAlign.Start)
          .layoutWeight(1)
        }
        .width('100%')
        .margin({ top: 18 })
        Row({ space: 8 }) {
          this.Chip('SoC ' + s(deviceInfo.chipType))
          this.Chip('功率 ' + this.powerW)
          this.Chip(this.lightDesc())
        }
        .margin({ top: 16 })
        Row() {
          Text('▎ OpenGL ES').fontSize(13).fontColor('#A9C6F5')
          Blank()
          Text('—').fontSize(13).fontColor('#DCE9FF')
        }
        .width('100%').padding(12).borderRadius(16)
        .backgroundColor('rgba(24,34,66,0.65)').margin({ top: 12 })
        Row() {
          Text('▎ Vulkan').fontSize(13).fontColor('#A9C6F5')
          Blank()
          Text('—').fontSize(13).fontColor('#DCE9FF')
        }
        .width('100%').padding(12).borderRadius(16)
        .backgroundColor('rgba(24,34,66,0.65)').margin({ top: 8 })
      }

      Row({ space: 14 }) {
        Column() {
          Row() {
            Text('实时功率').fontSize(16).fontColor('#FFFFFF')
            Blank()
            Text(this.chargeState === '充电中' ? '充电中' : '放电中')
              .fontSize(13).fontColor('#8FA3C8')
          }
          .width('100%')
          Text(this.powerW).fontSize(36).fontWeight(FontWeight.Bold)
            .fontColor('#8FC3F5').margin({ top: 10 })
          Text(this.voltV + ' · ' + this.currMa).fontSize(13)
            .fontColor('#B9CBEA').margin({ top: 6 })
          Text(this.battTemp).fontSize(13).fontColor('#B9CBEA').margin({ top: 4 })
          this.Spark(this.powerHist, '#E8B34B')
        }
        .layoutWeight(1).padding(18).borderRadius(28)
        .backgroundColor('rgba(13,19,40,0.78)')
        .border({ width: 1, color: 'rgba(130,170,255,0.18)' })

        Column() {
          Row() {
            Text('CPU').fontSize(16).fontColor('#FFFFFF')
            Blank()
            Text(this.cpuPct < 0 ? '—' : this.cpuPct.toString() + '%')
              .fontSize(14).fontColor('#B9CBEA')
          }
          .width('100%')
          this.Ring(this.cpuPct, '', '#8FC3F5', 104)
          Text(this.cores + ' · 原生探针').fontSize(12).fontColor('#8FA3C8')
            .margin({ top: 8 })
        }
        .layoutWeight(1).padding(18).borderRadius(28)
        .backgroundColor('rgba(13,19,40,0.78)')
        .border({ width: 1, color: 'rgba(130,170,255,0.18)' })
      }
      .width('100%')

      Row({ space: 14 }) {
        Column() {
          Text('快捷入口').fontSize(16).fontColor('#FFFFFF')
          Row({ space: 10 }) {
            this.Quick('▦', '设备', 'device')
            this.Quick('⚙', '系统', 'system')
            this.Quick('⧉', '芯片', 'chip')
          }
          .margin({ top: 12 })
          Row({ space: 10 }) {
            this.Quick('≋', '传感器', 'sensor')
            this.Quick('≀', '网络', 'network')
            this.Quick('✂', '工具', 'tools')
          }
          .margin({ top: 10 })
        }
        .layoutWeight(1).padding(18).borderRadius(28)
        .backgroundColor('rgba(13,19,40,0.78)')
        .border({ width: 1, color: 'rgba(130,170,255,0.18)' })

        Column() {
          Row() {
            Text('实时负载').fontSize(16).fontColor('#FFFFFF')
            Blank()
            Text('CPU ' + (this.cpuPct < 0 ? '—' : this.cpuPct.toString() + '%'))
              .fontSize(13).fontColor('#8FA3C8')
          }
          .width('100%')
          Row() {
            this.Spark(this.cpuHist, '#8FC3F5')
            this.Ring(this.memPct, this.memAvailGB, '#C99BF5', 96)
          }
          .margin({ top: 10 })
        }
        .layoutWeight(1).padding(18).borderRadius(28)
        .backgroundColor('rgba(13,19,40,0.78)')
        .border({ width: 1, color: 'rgba(130,170,255,0.18)' })
      }
      .width('100%')
    }
    .width('100%')
  }

  @Builder
  Quick(icon: string, title: string, key: string) {
    Column() {
      Stack() {
        Circle().width(48).height(48).fill('rgba(24,34,66,0.9)')
        Text(icon).fontSize(20).fontColor('#A9C6F5')
      }
      Text(title).fontSize(12).fontColor('#DCE9FF').margin({ top: 5 })
    }
    .onClick(() => {
      this.openDetail(key);
    })
  }

  @Builder
  Spark(data: number[], color: string) {
    Polyline()
      .points(this.sparkPoints(data))
      .width(130)
      .height(36)
      .stroke(color)
      .strokeWidth(2)
      .fill('rgba(90,140,230,0.15)')
      .margin({ top: 10 })
  }

  sparkPoints(data: number[]): Array<[number, number]> {
    const pts: Array<[number, number]> = [];
    if (data.length < 2) {
      pts.push([0, 30]);
      pts.push([130, 30]);
      return pts;
    }
    let max: number = 0.001;
    for (let i: number = 0; i < data.length; i++) {
      if (data[i] > max) {
        max = data[i];
      }
    }
    for (let i: number = 0; i < data.length; i++) {
      const x: number = i * 130 / (data.length - 1);
      const y: number = 34 - (data[i] / max) * 30;
      pts.push([x, y]);
    }
    return pts;
  }

  // ---------- 五个页面 ----------
  @Builder
  DevicePage() {
    Column() {
      this.TopCard('▦', this.modelName(), this.osName(),
        this.soc < 0 ? '—' : this.soc.toString() + '%',
        this.soc < 0 ? '—' : this.soc.toString() + '%', '电量',
        this.memPct < 0 ? '—' : this.memPct.toString() + '%', '内存',
        this.freeStore, '可用存储',
        this.lightLux, '环境光')
      this.SectionHead('设备', '身份 · 屏幕 · 电池 · 存储 · 内存 · 相机 · 音频')
      this.EntryGrid(['device', 'screen', 'battery', 'storage', 'memory', 'camera', 'audio'])
    }
    .width('100%')
  }

  @Builder
  SystemPage() {
    Column() {
      this.TopCard('⚙', this.osName(), s(deviceInfo.osFullName), '可用',
        this.cores, 'CPU',
        deviceInfo.sdkApiVersion.toString(), 'API',
        '可用', '原生探针',
        '—', '充电')
      this.SectionHead('系统', '版本 · 能力 · 工具 · 外观 · 卡片 · 关于')
      this.EntryGrid(['system', 'ability', 'tools', 'appearance', 'card', 'about'])
      this.Footer()
    }
    .width('100%')
  }

  @Builder
  HardwarePage() {
    Column() {
      this.TopCard('⧉', s(deviceInfo.chipType), 'GPU —', '硬件',
        this.cpuPct < 0 ? '—' : this.cpuPct.toString() + '%', 'CPU 负载',
        this.powerW, '实时功率',
        this.battTemp, '电池温度',
        this.refreshHz, '刷新率')
      this.SectionHead('硬件', '芯片 · 传感器 · 网络 · 定位')
      this.EntryGrid(['chip', 'sensor', 'network', 'location'])
      this.Footer()
    }
    .width('100%')
  }

  @Builder
  AllPage() {
    Column() {
      this.SectionHead('全部', '17 个入口 · 全部可下钻')
      this.EntryGrid(['device', 'system', 'chip', 'sensor', 'screen', 'battery',
        'network', 'location', 'storage', 'memory', 'camera', 'audio',
        'ability', 'tools', 'appearance', 'card', 'about'])
      this.Footer()
    }
    .width('100%')
  }

  @Builder
  Footer() {
    Column() {
      Text('Lumisle · DEVICE ATLAS').fontSize(14).fontColor('#8FA3C8')
      Text('HarmonyOS 7.0 · 数据只留在本机').fontSize(13).fontColor('#6E82A8')
        .margin({ top: 4 })
    }
    .margin({ top: 28, bottom: 10 })
  }

  // ---------- 详情 ----------
  openDetail(key: string): void {
    this.detail = key;
    const empty: RowItem[] = [];
    this.extraRows = empty;
    if (key === 'sensor') {
      this.loadSensors();
    }
    if (key === 'network') {
      this.loadNetwork();
    }
    if (key === 'location') {
      this.loadLocation();
    }
    if (key === 'camera') {
      this.loadCamera();
    }
    if (key === 'audio') {
      this.loadAudio();
    }
  }

  loadSensors(): void {
    const rows: RowItem[] = [];
    try {
      const list: sensor.Sensor[] = sensor.getSensorListSync();
      rows.push({ k: '传感器数量', v: list.length.toString() });
      for (let i: number = 0; i < list.length && i < 40; i++) {
        rows.push({ k: list[i].sensorName, v: s(list[i].vendorName) });
      }
    } catch (e) {
      rows.push({ k: '传感器列表', v: '—' });
    }
    this.extraRows = rows;
  }

  loadNetwork(): void {
    const rows: RowItem[] = [];
    try {
      const net: connection.NetHandle = connection.getDefaultNetSync();
      const cap: connection.NetCapabilities = connection.getNetCapabilitiesSync(net);
      const types: string[] = [];
      for (let i: number = 0; i < cap.bearerTypes.length; i++) {
        const t: connection.NetBearType = cap.bearerTypes[i];
        types.push(t === connection.NetBearType.BEARER_WIFI ? 'Wi-Fi' :
          t === connection.NetBearType.BEARER_CELLULAR ? '蜂窝' :
          t === connection.NetBearType.BEARER_ETHERNET ? '以太网' : t.toString());
      }
      rows.push({ k: '默认网络', v: types.length > 0 ? types.join(' / ') : '—' });
      rows.push({ k: '下行带宽', v: (cap.linkDownBandwidthKbps ?? 0).toString() + ' Kbps' });
      rows.push({ k: '上行带宽', v: (cap.linkUpBandwidthKbps ?? 0).toString() + ' Kbps' });
      const props: connection.ConnectionProperties =
        connection.getConnectionPropertiesSync(net);
      if (props.linkAddresses !== undefined) {
        for (let i: number = 0; i < props.linkAddresses.length; i++) {
          rows.push({ k: 'IP 地址', v: props.linkAddresses[i].address.address });
        }
      }
      if (props.dnses !== undefined) {
        for (let i: number = 0; i < props.dnses.length; i++) {
          rows.push({ k: 'DNS', v: props.dnses[i].address });
        }
      }
    } catch (e) {
      rows.push({ k: '网络状态', v: '—' });
    }
    this.extraRows = rows;
  }

  loadLocation(): void {
    const rows: RowItem[] = [];
    try {
      rows.push({ k: '定位开关', v: geoLocationManager.isLocationEnabled() ? '已开启' : '未开启' });
    } catch (e) {
      rows.push({ k: '定位开关', v: '—' });
    }
    this.extraRows = rows;
    geoLocationManager.getCurrentLocation().then((loc: geoLocationManager.Location) => {
      const r: RowItem[] = rows.slice();
      r.push({ k: '纬度', v: loc.latitude.toString() });
      r.push({ k: '经度', v: loc.longitude.toString() });
      r.push({ k: '精度', v: loc.accuracy.toString() + ' m' });
      r.push({ k: '海拔', v: loc.altitude.toString() + ' m' });
      this.extraRows = r;
    }).catch(() => {
      const r: RowItem[] = rows.slice();
      r.push({ k: '坐标', v: '—（无权限或容器无定位）' });
      this.extraRows = r;
    });
  }
  loadCamera(): void {
    const rows: RowItem[] = [];
    try {
      if (this.ctx === undefined) {
        rows.push({ k: '相机', v: '—' });
      } else {
        const mgr: camera.CameraManager = camera.getCameraManager(this.ctx);
        const cams: camera.CameraDevice[] = mgr.getSupportedCameras();
        rows.push({ k: '镜头数量', v: cams.length.toString() });
        for (let i: number = 0; i < cams.length; i++) {
          rows.push({
            k: '镜头 ' + (i + 1).toString(),
            v: '位置 ' + cams[i].cameraPosition.toString() +
              ' · 类型 ' + cams[i].cameraType.toString()
          });
        }
      }
    } catch (e) {
      rows.push({ k: '相机', v: '—（容器无相机或无权限）' });
    }
    this.extraRows = rows;
  }
  loadAudio(): void {
    const rows: RowItem[] = [];
    try {
      const mgr: audio.AudioManager = audio.getAudioManager();
      const vol: audio.AudioVolumeGroupManager = mgr.getVolumeManager().getVolumeGroupManagerSync(0);
      rows.push({ k: '媒体音量', v: vol.getVolumeSync(audio.AudioVolumeType.MEDIA).toString() });
      rows.push({ k: '铃声音量', v: vol.getVolumeSync(audio.AudioVolumeType.RINGTONE).toString() });
      const devs: audio.AudioDeviceDescriptor[] =
        mgr.getRoutingManager().getDevicesSync(audio.DeviceFlag.OUTPUT_DEVICES_FLAG);
      rows.push({ k: '输出设备数', v: devs.length.toString() });
      for (let i: number = 0; i < devs.length; i++) {
        rows.push({ k: '输出 ' + (i + 1).toString(), v: s(devs[i].displayName) });
      }
    } catch (e) {
      rows.push({ k: '音频', v: '—' });
    }
    this.extraRows = rows;
  }
  detailTitle(): string {
    for (let i: number = 0; i < ENTRIES.length; i++) {
      if (ENTRIES[i].key === this.detail) {
        return ENTRIES[i].title;
      }
    }
    return '';
  }

  detailRows(): RowItem[] {
    const d: string = this.detail;
    if (d === 'device') {
      return [
        { k: '市场名', v: s(deviceInfo.marketName) },
        { k: '产品型号', v: s(deviceInfo.productModel) },
        { k: '产品系列', v: s(deviceInfo.productSeries) },
        { k: '品牌', v: s(deviceInfo.brand) },
        { k: '制造商', v: s(deviceInfo.manufacture) },
        { k: '硬件型号', v: s(deviceInfo.hardwareModel) },
        { k: '软件型号', v: s(deviceInfo.softwareModel) },
        { k: '设备类型', v: s(deviceInfo.deviceType) },
        { k: '设备颜色', v: s(deviceInfo.deviceColor) },
        { k: '开机次数', v: deviceInfo.bootCount.toString() },
        { k: '性能等级', v: deviceInfo.performanceClass.toString() },
      ];
    }
    if (d === 'system') {
      return [
        { k: '系统', v: this.osName() },
        { k: '完整版本', v: s(deviceInfo.osFullName) },
        { k: '显示版本', v: s(deviceInfo.displayVersion) },
        { k: '增量版本', v: s(deviceInfo.incrementalVersion) },
        { k: 'API 版本', v: deviceInfo.sdkApiVersion.toString() },
        { k: '首发 API', v: deviceInfo.firstApiVersion.toString() },
        { k: '安全补丁', v: s(deviceInfo.securityPatchTag) },
        { k: '构建类型', v: s(deviceInfo.buildType) },
        { k: '构建时间', v: s(deviceInfo.buildTime) },
        { k: 'Bootloader', v: s(deviceInfo.bootloaderVersion) },
        { k: 'ABI', v: s(deviceInfo.abiList) },
        { k: '发布类型', v: s(deviceInfo.osReleaseType) },
      ];
    }
    if (d === 'chip') {
      return [
        { k: 'SoC', v: s(deviceInfo.chipType) },
        { k: 'CPU 核心', v: this.cores },
        { k: 'CPU 占用', v: this.cpuPct < 0 ? '—' : this.cpuPct.toString() + '%' },
        { k: 'GPU', v: '—' },
        { k: 'OpenGL ES', v: '—' },
        { k: 'Vulkan', v: '—' },
        { k: 'ABI', v: s(deviceInfo.abiList) },
        { k: '热等级', v: this.thermalText() },
      ];
    }
    if (d === 'screen') {
      return this.screenRows();
    }
    if (d === 'battery') {
      return [
        { k: '电量', v: this.soc < 0 ? '—' : this.soc.toString() + '%' },
        { k: '充电状态', v: this.chargeState },
        { k: '电压', v: this.voltV },
        { k: '电流', v: this.currMa },
        { k: '实时功率', v: this.powerW },
        { k: '电池温度', v: this.battTemp },
        { k: '电池技术', v: s(batteryInfo.technology) },
        { k: '健康状态', v: this.healthText() },
        { k: '充电器类型', v: this.pluggedText() },
        { k: '电池在位', v: batteryInfo.isBatteryPresent ? '是' : '否' },
      ];
    }
    if (d === 'storage') {
      return [
        { k: '总容量', v: this.totalStore },
        { k: '可用容量', v: this.freeStore },
        { k: '沙箱目录', v: this.ctx !== undefined ? this.ctx.filesDir : '—' },
        { k: '缓存目录', v: this.ctx !== undefined ? this.ctx.cacheDir : '—' },
      ];
    }
    if (d === 'memory') {
      return this.memoryRows();
    }
    if (d === 'sensor') {
      const head: RowItem[] = [{ k: '环境光', v: this.lightLux }];
      return head.concat(this.extraRows);
    }
    if (d === 'network' || d === 'location' || d === 'camera' || d === 'audio') {
      return this.extraRows;
    }
    if (d === 'ability') {
      return [
        { k: '传感器', v: 'SystemCapability.Sensors.Sensor' },
        { k: '电池', v: 'SystemCapability.PowerManager.BatteryManager.Core' },
        { k: '网络', v: 'SystemCapability.Communication.NetManager.Core' },
        { k: '定位', v: 'SystemCapability.Location.Location.Core' },
        { k: '相机', v: 'SystemCapability.Multimedia.Camera.Core' },
        { k: '音频', v: 'SystemCapability.Multimedia.Audio.Core' },
      ];
    }
    if (d === 'tools') {
      return [
        { k: '环境光', v: this.lightLux },
        { k: '实时功率', v: this.powerW },
        { k: 'CPU 占用', v: this.cpuPct < 0 ? '—' : this.cpuPct.toString() + '%' },
        { k: '热等级', v: this.thermalText() },
      ];
    }
    if (d === 'appearance') {
      return [
        { k: '主题', v: '深蓝黑玻璃' },
        { k: '导航栏', v: '底部玻璃悬浮' },
        { k: '卡片圆角', v: '28' },
      ];
    }
    if (d === 'card') {
      return [{ k: '桌面组件', v: '未提供（本版无卡片）' }];
    }
    if (d === 'about') {
      return [
        { k: '应用', v: 'Lumisle · 设备信息实验室' },
        { k: '版本', v: '1.0.0（wan 专属复刻）' },
        { k: '数据来源', v: '鸿蒙系统接口，读容器环境' },
        { k: '边界', v: '读不到的显示 —，不编造' },
      ];
    }
    return [];
  }

  thermalText(): string {
    try {
      return thermal.getThermalLevel().toString();
    } catch (e) {
      return '—';
    }
  }

  healthText(): string {
    const h: batteryInfo.BatteryHealthState = batteryInfo.healthStatus;
    if (h === batteryInfo.BatteryHealthState.GOOD) {
      return '正常';
    }
    if (h === batteryInfo.BatteryHealthState.OVERHEAT) {
      return '过热';
    }
    if (h === batteryInfo.BatteryHealthState.COLD) {
      return '低温';
    }
    return '—';
  }

  pluggedText(): string {
    const p: batteryInfo.BatteryPluggedType = batteryInfo.pluggedType;
    if (p === batteryInfo.BatteryPluggedType.AC) {
      return 'AC';
    }
    if (p === batteryInfo.BatteryPluggedType.USB) {
      return 'USB';
    }
    if (p === batteryInfo.BatteryPluggedType.WIRELESS) {
      return '无线';
    }
    return '未连接';
  }

  screenRows(): RowItem[] {
    try {
      const d: display.Display = display.getDefaultDisplaySync();
      return [
        { k: '分辨率', v: d.width.toString() + ' × ' + d.height.toString() },
        { k: '刷新率', v: d.refreshRate.toString() + ' Hz' },
        { k: '密度 DPI', v: d.densityDPI.toString() },
        { k: '像素密度', v: d.densityPixels.toString() },
        { k: '缩放密度', v: d.scaledDensity.toString() },
        { k: '方向', v: d.orientation.toString() },
        { k: '显示 ID', v: d.id.toString() },
      ];
    } catch (e) {
      return [{ k: '屏幕', v: '—' }];
    }
  }

  memoryRows(): RowItem[] {
    const rows: RowItem[] = [
      { k: '内存占用', v: this.memPct < 0 ? '—' : this.memPct.toString() + '%' },
      { k: '可用内存', v: this.memAvailGB },
    ];
    const mem: string = this.readProc('/proc/meminfo');
    if (mem.length > 0) {
      const total: number = this.procKb(mem, 'MemTotal:');
      const swapT: number = this.procKb(mem, 'SwapTotal:');
      const swapF: number = this.procKb(mem, 'SwapFree:');
      if (total > 0) {
        rows.push({ k: '物理内存', v: (total / 1048576).toFixed(2) + ' GB' });
      }
      if (swapT >= 0) {
        rows.push({ k: '交换空间', v: (swapT / 1048576).toFixed(2) + ' GB' });
        rows.push({ k: '交换可用', v: (swapF / 1048576).toFixed(2) + ' GB' });
      }
    }
    try {
      rows.push({ k: '本应用 PSS', v: (Number(hidebug.getPss()) / 1048576).toFixed(1) + ' MB' });
      rows.push({
        k: 'Native 堆',
        v: (Number(hidebug.getNativeHeapSize()) / 1048576).toFixed(1) + ' MB'
      });
    } catch (e) {
    }
    return rows;
  }

  @Builder
  DetailPage() {
    Column() {
      Row() {
        Text('‹').fontSize(30).fontColor('#FFFFFF')
          .padding({ right: 14 })
          .onClick(() => {
            this.detail = '';
          })
        Text(this.detailTitle()).fontSize(24).fontWeight(FontWeight.Bold)
          .fontColor('#FFFFFF')
      }
      .width('100%')
      .margin({ bottom: 14 })
      GlassCard() {
        ForEach(this.detailRows(), (row: RowItem, idx: number) => {
          Row() {
            Text(row.k).fontSize(15).fontColor('#8FA3C8')
            Blank()
            Text(row.v).fontSize(15).fontColor('#FFFFFF')
              .textAlign(TextAlign.End)
          }
          .width('100%')
          .padding({ top: 11, bottom: 11 })
          .border({
            width: { bottom: idx < this.detailRows().length - 1 ? 1 : 0 },
            color: 'rgba(130,170,255,0.12)'
          })
        }, (row: RowItem) => row.k + row.v)
      }
    }
    .width('100%')
  }

  // ---------- 主框架 ----------
  @Builder
  NavItem(idx: number, icon: string, title: string) {
    Column() {
      Text(icon).fontSize(22)
        .fontColor(this.tab === idx ? '#FFFFFF' : '#7E93BC')
      Text(title).fontSize(11)
        .fontColor(this.tab === idx ? '#FFFFFF' : '#7E93BC')
        .margin({ top: 2 })
    }
    .layoutWeight(1)
    .padding({ top: 8, bottom: 8 })
    .borderRadius(24)
    .backgroundColor(this.tab === idx ? 'rgba(90,130,210,0.35)' : 'transparent')
    .onClick(() => {
      this.tab = idx;
      this.detail = '';
    })
  }

  build() {
    Stack({ alignContent: Alignment.Bottom }) {
      Column() {
        Row() {
          Column() {
            Text('Lumisle').fontSize(30).fontWeight(FontWeight.Bold)
              .fontColor('#FFFFFF')
            Text('· 设备信息实验室').fontSize(14).fontColor('#8FA3C8')
              .margin({ top: 2 })
          }
          .alignItems(HorizontalAlign.Start)
          .layoutWeight(1)
          Text('⌕').fontSize(22).fontColor('#DCE9FF')
            .width(46).height(46).textAlign(TextAlign.Center)
            .borderRadius(23).backgroundColor('rgba(24,34,66,0.8)')
          Text('▭').fontSize(20).fontColor('#DCE9FF')
            .width(46).height(46).textAlign(TextAlign.Center)
            .borderRadius(23).backgroundColor('rgba(24,34,66,0.8)')
            .margin({ left: 10 })
          Text('⚙').fontSize(22).fontColor('#DCE9FF')
            .width(46).height(46).textAlign(TextAlign.Center)
            .borderRadius(23).backgroundColor('rgba(24,34,66,0.8)')
            .margin({ left: 10 })
            .onClick(() => {
              this.openDetail('about');
            })
        }
        .width('100%')
        .padding({ left: 18, right: 18, top: 16, bottom: 12 })

        Scroll() {
          Column() {
            if (this.detail.length > 0) {
              this.DetailPage()
            } else if (this.tab === 0) {
              this.OverviewPage()
            } else if (this.tab === 1) {
              this.DevicePage()
            } else if (this.tab === 2) {
              this.SystemPage()
            } else if (this.tab === 3) {
              this.HardwarePage()
            } else {
              this.AllPage()
            }
          }
          .padding({ left: 16, right: 16, bottom: 110 })
        }
        .layoutWeight(1)
        .scrollBar(BarState.Off)
      }
      .width('100%')
      .height('100%')
      .backgroundColor('#05070F')

      Row() {
        this.NavItem(0, '⌂', '概览')
        this.NavItem(1, '▦', '设备')
        this.NavItem(2, '⚙', '系统')
        this.NavItem(3, '⧉', '硬件')
        this.NavItem(4, '▭', '全部')
      }
      .width('92%')
      .padding(8)
      .margin({ bottom: 18 })
      .borderRadius(32)
      .backgroundColor('rgba(20,30,60,0.72)')
      .backdropBlur(24)
      .border({ width: 1, color: 'rgba(150,190,255,0.35)' })
      .shadow({ radius: 30, color: 'rgba(30,80,200,0.35)', offsetY: 8 })
    }
    .width('100%')
    .height('100%')
    .backgroundColor('#05070F')
  }

}
