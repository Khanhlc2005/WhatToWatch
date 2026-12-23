import logging
import os

import requests
from dotenv import load_dotenv

# Tải các biến môi trường từ file .env
load_dotenv()

logging.basicConfig(level=logging.INFO)
logger = logging.getLogger(__name__)

class OllamaClient:
    def __init__(self):
        """Khởi tạo client kết nối với Ollama dựa trên biến môi trường."""
        self.base_url = os.getenv("OLLAMA_BASE_URL", "http://localhost:11434")
        self.model_name = os.getenv("OLLAMA_MODEL_NAME", "qwen2.5:3b")

    def generate(
        self,
        prompt: str,
        system_prompt: str | None = None,
        response_format: dict | None = None,
    ) -> str:
        """
        Gửi prompt tới mô hình LLM qua API của Ollama.
        """
        url = f"{self.base_url}/api/generate"
        
        payload = {
            "model": self.model_name,
            "prompt": prompt,
            "stream": False  # Đặt thành True nếu muốn handle streaming response
        }
        
        if system_prompt:
            payload["system"] = system_prompt
        if response_format is not None:
            payload["format"] = response_format
            # Ollama's default window silently drops the start of a long prompt (rules and movie data).
            payload["options"] = {"temperature": 0, "num_predict": 512,
                                  "num_ctx": int(os.getenv("OLLAMA_NUM_CTX", "8192"))}

        try:
            response = requests.post(url, json=payload, timeout=(5, int(os.getenv("OLLAMA_READ_TIMEOUT_SECONDS", "300"))))
            response.raise_for_status()
            data = response.json()
            return data.get("response", "")
        except requests.exceptions.RequestException as e:
            logger.error(f"Lỗi khi kết nối tới Ollama API: {e}")
            raise
