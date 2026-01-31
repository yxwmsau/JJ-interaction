import os
import sys
import torch
from torch.utils import cpp_extension

print("--- Environment Debug Info ---")
print(f"Python: {sys.version}")
print(f"Torch: {torch.__version__}")
print(f"Torch CUDA built: {torch.version.cuda}")

cuda_home_env = os.environ.get('CUDA_HOME')
print(f"os.environ['CUDA_HOME']: {cuda_home_env}")

if cuda_home_env:
    print(f"Path exists? {os.path.exists(cuda_home_env)}")
    bin_path = os.path.join(cuda_home_env, 'bin', 'nvcc.exe')
    print(f"nvcc exists at {bin_path}? {os.path.exists(bin_path)}")
else:
    print("CUDA_HOME environment variable is NOT set.")

# Let torch try to resolve it
try:
    resolved_home = cpp_extension._find_cuda_home()
    print(f"torch resolved CUDA_HOME: {resolved_home}")
except Exception as e:
    print(f"Error resolving CUDA_HOME: {e}")

print("Path variable:", os.environ.get('PATH'))
