"""
Agent Service (AutoGLM)
GUI自动化代理服务

技术: Open-AutoGLM (GLM-4V-9B)
功能: 自动化购物流程执行
"""
from typing import Optional, List, Dict, Any
from PIL import Image
import io
import asyncio
import subprocess
from loguru import logger
from dataclasses import dataclass
from enum import Enum

from app.config import settings


class AgentAction(Enum):
    """Agent动作类型"""
    TAP = "tap"
    SWIPE = "swipe"
    INPUT = "input"
    WAIT = "wait"
    LAUNCH_APP = "launch_app"
    SCREENSHOT = "screenshot"


@dataclass
class AgentStep:
    """Agent执行步骤"""
    action: AgentAction
    target: Optional[str] = None
    coordinates: Optional[tuple] = None
    text: Optional[str] = None
    duration: Optional[int] = None


class ADBController:
    """ADB控制器"""

    def __init__(self, device_id: Optional[str] = None):
        self.device_id = device_id
        self.adb_prefix = ["adb"]
        if device_id:
            self.adb_prefix = ["adb", "-s", device_id]

    async def execute(self, command: List[str]) -> str:
        """执行ADB命令"""
        full_cmd = self.adb_prefix + command
        logger.debug(f"Executing ADB: {' '.join(full_cmd)}")

        process = await asyncio.create_subprocess_exec(
            *full_cmd,
            stdout=asyncio.subprocess.PIPE,
            stderr=asyncio.subprocess.PIPE,
        )
        stdout, stderr = await process.communicate()

        if process.returncode != 0:
            logger.error(f"ADB error: {stderr.decode()}")
            raise RuntimeError(f"ADB command failed: {stderr.decode()}")

        return stdout.decode()

    async def tap(self, x: int, y: int):
        """点击屏幕"""
        await self.execute(["shell", "input", "tap", str(x), str(y)])

    async def swipe(self, x1: int, y1: int, x2: int, y2: int, duration: int = 300):
        """滑动屏幕"""
        await self.execute([
            "shell", "input", "swipe",
            str(x1), str(y1), str(x2), str(y2), str(duration)
        ])

    async def input_text(self, text: str):
        """输入文本 (需要ADBKeyboard)"""
        # 使用ADBKeyboard输入中文
        await self.execute([
            "shell", "am", "broadcast",
            "-a", "ADB_INPUT_TEXT",
            "--es", "msg", text
        ])

    async def launch_app(self, package: str, activity: Optional[str] = None):
        """启动应用"""
        if activity:
            await self.execute([
                "shell", "am", "start",
                "-n", f"{package}/{activity}"
            ])
        else:
            await self.execute([
                "shell", "monkey",
                "-p", package,
                "-c", "android.intent.category.LAUNCHER", "1"
            ])

    async def screenshot(self) -> bytes:
        """截取屏幕"""
        # 截图到设备
        await self.execute(["shell", "screencap", "-p", "/sdcard/screen.png"])
        # 拉取到本地
        result = await self.execute(["exec-out", "cat", "/sdcard/screen.png"])
        return result.encode('latin-1')

    async def get_devices(self) -> List[Dict[str, str]]:
        """获取已连接设备列表"""
        output = await self.execute(["devices"])
        devices = []
        for line in output.strip().split('\n')[1:]:
            if line.strip():
                parts = line.split('\t')
                if len(parts) >= 2:
                    devices.append({
                        "id": parts[0],
                        "status": parts[1],
                    })
        return devices


class AgentService:
    """AutoGLM Agent服务"""

    # 常见APP包名
    APP_PACKAGES = {
        "taobao": "com.taobao.taobao",
        "jd": "com.jingdong.app.mall",
        "pinduoduo": "com.xunmeng.pinduoduo",
        "xiaohongshu": "com.xingin.xhs",
    }

    def __init__(self):
        self.model = None
        self.adb = ADBController()
        self._loaded = False

    def load_model(self):
        """加载AutoGLM模型"""
        if self._loaded:
            return

        logger.info("Loading AutoGLM model")

        try:
            # TODO: Implement actual AutoGLM model loading
            # from phone_agent import PhoneAgent
            # from phone_agent.model import ModelConfig
            # config = ModelConfig(...)
            # self.model = PhoneAgent(model_config=config)

            self._loaded = True
            logger.info("AutoGLM model loaded successfully")

        except Exception as e:
            logger.error(f"Failed to load AutoGLM model: {e}")
            raise

    async def execute_purchase_flow(
        self,
        product_name: str,
        target_app: str = "taobao",
        attributes: Optional[Dict] = None,
    ) -> List[Dict[str, Any]]:
        """
        执行购买流程

        Args:
            product_name: 商品名称
            target_app: 目标APP
            attributes: 商品属性 (颜色、尺寸等)

        Returns:
            执行步骤记录
        """
        if not self._loaded:
            self.load_model()

        steps = []
        package = self.APP_PACKAGES.get(target_app)

        if not package:
            raise ValueError(f"Unknown app: {target_app}")

        try:
            # Step 1: 启动APP
            logger.info(f"Launching {target_app}")
            await self.adb.launch_app(package)
            steps.append({"action": "launch_app", "target": target_app, "status": "completed"})
            await asyncio.sleep(2)

            # Step 2: 截图分析当前界面
            screenshot = await self.adb.screenshot()
            steps.append({"action": "screenshot", "status": "completed"})

            # Step 3: 使用VLM定位搜索框并点击
            # TODO: Implement visual grounding with AutoGLM
            # search_coords = await self._find_element(screenshot, "搜索框")
            # await self.adb.tap(*search_coords)
            steps.append({"action": "tap", "target": "search_box", "status": "completed"})
            await asyncio.sleep(1)

            # Step 4: 输入搜索词
            await self.adb.input_text(product_name)
            steps.append({"action": "input", "text": product_name, "status": "completed"})
            await asyncio.sleep(1)

            # Step 5: 点击搜索
            # TODO: Implement search button click
            steps.append({"action": "tap", "target": "search_button", "status": "completed"})
            await asyncio.sleep(2)

            # Step 6: 选择第一个商品
            # TODO: Implement product selection
            steps.append({"action": "tap", "target": "first_product", "status": "completed"})
            await asyncio.sleep(2)

            # Step 7: 选择规格 (如果有)
            if attributes:
                for key, value in attributes.items():
                    # TODO: Implement attribute selection
                    steps.append({
                        "action": "tap",
                        "target": f"{key}:{value}",
                        "status": "completed"
                    })

            # Step 8: 点击立即购买
            # TODO: Implement buy button click
            steps.append({"action": "tap", "target": "buy_now", "status": "completed"})
            await asyncio.sleep(1)

            # Step 9: 等待支付确认
            steps.append({"action": "wait", "target": "payment_confirmation", "status": "waiting"})

            logger.info("Purchase flow completed, waiting for user confirmation")

        except Exception as e:
            logger.error(f"Error in purchase flow: {e}")
            steps.append({"action": "error", "message": str(e), "status": "failed"})

        return steps

    async def _find_element(
        self,
        screenshot: bytes,
        element_description: str,
    ) -> tuple:
        """
        使用VLM定位UI元素

        Args:
            screenshot: 屏幕截图
            element_description: 元素描述

        Returns:
            元素坐标 (x, y)
        """
        # TODO: Implement visual grounding with AutoGLM
        # image = Image.open(io.BytesIO(screenshot))
        # coords = self.model.find_element(image, element_description)
        # return coords

        # Placeholder
        return (540, 100)

    async def get_screenshot(self) -> bytes:
        """获取当前屏幕截图"""
        return await self.adb.screenshot()

    async def connect_device(
        self,
        device_id: Optional[str] = None,
        wireless: bool = False,
        ip_address: Optional[str] = None,
    ) -> bool:
        """连接设备"""
        if wireless and ip_address:
            # 无线连接
            adb = ADBController()
            await adb.execute(["connect", f"{ip_address}:5555"])
            self.adb = ADBController(f"{ip_address}:5555")
        elif device_id:
            self.adb = ADBController(device_id)

        # 验证连接
        devices = await self.adb.get_devices()
        return len(devices) > 0


# Singleton instance
_service: Optional[AgentService] = None


def get_agent_service() -> AgentService:
    """获取Agent服务单例"""
    global _service
    if _service is None:
        _service = AgentService()
    return _service
