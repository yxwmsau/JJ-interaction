#!/bin/bash
#
# RealityLink - 部署脚本
#

set -e

echo "=========================================="
echo "RealityLink - 部署脚本"
echo "=========================================="

# 检查参数
if [ "$1" == "server" ]; then
    deploy_server
elif [ "$1" == "android" ]; then
    deploy_android
elif [ "$1" == "all" ]; then
    deploy_server
    deploy_android
else
    echo "用法: ./deploy.sh [server|android|all]"
    exit 1
fi

deploy_server() {
    echo ""
    echo "部署云端服务..."
    echo ""

    cd server

    # 创建虚拟环境
    if [ ! -d "venv" ]; then
        echo "创建虚拟环境..."
        python3 -m venv venv
    fi

    # 激活虚拟环境
    source venv/bin/activate

    # 安装依赖
    echo "安装依赖..."
    pip install -r requirements.txt

    # 创建.env文件
    if [ ! -f ".env" ]; then
        echo "创建.env配置文件..."
        cat > .env << EOF
# RealityLink Server Configuration
DEBUG=true
HOST=0.0.0.0
PORT=38000

# Model paths
MODEL_BASE_PATH=./models

# GPU settings
DEVICE=cuda
GPU_MEMORY_FRACTION=0.9

# Redis (可选)
REDIS_HOST=localhost
REDIS_PORT=6379
EOF
    fi

    echo ""
    echo "云端服务准备就绪！"
    echo "启动命令: cd server && source venv/bin/activate && uvicorn app.main:app --reload"
    echo ""

    cd ..
}

deploy_android() {
    echo ""
    echo "编译Android客户端..."
    echo ""

    cd android

    # 检查Android SDK
    if [ -z "$ANDROID_HOME" ]; then
        echo "警告: ANDROID_HOME 未设置"
        echo "请设置Android SDK路径"
    fi

    # 编译
    if [ -f "./gradlew" ]; then
        chmod +x ./gradlew
        ./gradlew assembleDebug
    else
        echo "创建Gradle Wrapper..."
        gradle wrapper
        ./gradlew assembleDebug
    fi

    echo ""
    echo "Android APK编译完成！"
    echo "APK路径: app/build/outputs/apk/debug/app-debug.apk"
    echo ""

    cd ..
}

echo ""
echo "=========================================="
echo "部署完成！"
echo "=========================================="
